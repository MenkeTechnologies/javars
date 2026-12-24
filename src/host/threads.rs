//! The thread runtime: every `java.lang.Thread` is a stackful coroutine.
//!
//! javars runs a program on one OS thread, whose thread-locals hold the Java
//! heap. A started thread therefore runs *concurrently* but not in parallel: it
//! is a coroutine with a native stack and a VM of its own, so it can be left at
//! any depth — inside a `forEach` callback, a comparator, a `synchronized`
//! block — and picked up again there. That is one of the schedules the Java
//! memory model allows a program, and a reproducible one.
//!
//! What the threads share is what Java's share. The heap is the OS thread's;
//! statics live in the VM's globals, so the globals travel with whichever
//! coroutine is running ([`Suspended`]).
//!
//! A thread gives way where a Java thread would block ([`park`]) — a contended
//! monitor, `join`, `sleep`, a lock or queue of `java.util.concurrent`, all of
//! which wait by re-testing their condition each time they are resumed — and,
//! in a loop that may be waiting for another thread to change a field, when its
//! time slice is used up ([`tick`]). The main thread is not a coroutine: when
//! *it* parks it resumes each of the others once.

use super::{invoke_closure, Fault, EXIT_CODE, FFI_ERROR, PENDING};
use corosensei::stack::DefaultStack;
use corosensei::{Coroutine, CoroutineResult, Yielder};
use fusevm::{Chunk, Value, VM};
use std::cell::{Cell, RefCell};
use std::collections::{HashMap, VecDeque};
use std::time::{Duration, Instant};

/// How long a thread runs before a loop that polls shared state gives way.
const SLICE: Duration = Duration::from_millis(5);
/// How long the process sleeps at most when every thread is waiting.
const IDLE_MAX: Duration = Duration::from_millis(1);
/// The native stack of a thread. It is reserved, not committed, so its size
/// costs only the pages a thread touches.
const STACK_BYTES: usize = 64 << 20;

/// One started thread.
struct Thread {
    body: Body,
    /// The `java.lang.Thread` object, what `currentThread()` answers.
    object: Value,
    daemon: bool,
    /// Its yielder, once it has run.
    yielder: *const Yielder<(), ()>,
}

/// A thread gets its stack and VM only when it first runs, so starting ten
/// thousand of them holds ten thousand closures and no more.
enum Body {
    New(Value),
    Running(Coroutine<(), (), ()>),
}

/// An object's monitor: the thread that holds it, and how many times over.
#[derive(Default)]
struct Monitor {
    owner: Option<u64>,
    depth: u32,
}

thread_local! {
    static READY: RefCell<VecDeque<Thread>> = const { RefCell::new(VecDeque::new()) };
    /// The yielder of the running coroutine; null while the main thread runs.
    static YIELDER: Cell<*const Yielder<(), ()>> = const { Cell::new(std::ptr::null()) };
    /// The running thread's `java.lang.Thread` object, `Undef` until the main
    /// thread is first asked for its own.
    static CURRENT: RefCell<Value> = const { RefCell::new(Value::Undef) };
    static MAIN: RefCell<Value> = const { RefCell::new(Value::Undef) };
    /// The VM globals (Java's statics) while they change hands.
    static GLOBALS: RefCell<Vec<Value>> = const { RefCell::new(Vec::new()) };
    static MONITORS: RefCell<HashMap<MonitorKey, Monitor>> = RefCell::new(HashMap::new());
    /// Bumped by everything that could let a waiting thread go on; a round of
    /// the threads that leaves it alone found them all waiting.
    static PROGRESS: Cell<u64> = const { Cell::new(0) };
    static IDLE: Cell<Duration> = const { Cell::new(Duration::ZERO) };
    static SLICE_END: Cell<Option<Instant>> = const { Cell::new(None) };
    static SLEEPERS: RefCell<Vec<Instant>> = const { RefCell::new(Vec::new()) };
    /// The shutdown hooks: each a `Thread` and the closure that runs it.
    static HOOKS: RefCell<Vec<(Value, Value)>> = const { RefCell::new(Vec::new()) };
    /// The program, for the VM each thread runs it on.
    static CHUNK: RefCell<Option<Chunk>> = const { RefCell::new(None) };
    /// The VMs and stacks of finished threads, for the next ones to reuse.
    static VMS: RefCell<Vec<VM>> = const { RefCell::new(Vec::new()) };
    static STACKS: RefCell<Vec<DefaultStack>> = const { RefCell::new(Vec::new()) };
}

/// What identifies an object for its monitor: its heap handle, or the address
/// of a string, which javars keeps outside the heap.
#[derive(PartialEq, Eq, Hash, Clone, Copy)]
enum MonitorKey {
    Object(u32),
    Str(usize),
    Other,
}

fn monitor_key(v: &Value) -> MonitorKey {
    match v {
        Value::Obj(id) => MonitorKey::Object(*id),
        Value::Str(s) => MonitorKey::Str(std::sync::Arc::as_ptr(s) as *const u8 as usize),
        _ => MonitorKey::Other,
    }
}

/// Forget the threads of the program before.
pub(super) fn reset() {
    abandon();
    CURRENT.with(|c| *c.borrow_mut() = Value::Undef);
    MAIN.with(|c| *c.borrow_mut() = Value::Undef);
    MONITORS.with(|m| m.borrow_mut().clear());
    SLEEPERS.with(|s| s.borrow_mut().clear());
    HOOKS.with(|h| h.borrow_mut().clear());
    VMS.with(|v| v.borrow_mut().clear());
    CHUNK.with(|c| *c.borrow_mut() = None);
    SLICE_END.with(|s| s.set(None));
}

/// Drop the threads that will never run again: a daemon's stack at exit. A
/// suspended coroutine is unwound when dropped, which would run through VM
/// frames nothing is waiting for; its stack is left to the process instead.
fn abandon() {
    READY.with(|r| r.borrow_mut().drain(..).for_each(std::mem::forget));
}

/// Whether the program is over: `System.exit`, or a fault no handler can see.
fn is_over() -> bool {
    EXIT_CODE.with(Cell::get).is_some() || FFI_ERROR.with(|e| e.borrow().is_some())
}

fn on_main() -> bool {
    YIELDER.with(Cell::get).is_null()
}

/// Note that something changed that a waiting thread may be waiting for.
pub(super) fn progress() {
    PROGRESS.with(|p| p.set(p.get() + 1));
}

/// The identity of the running thread, 0 for the main one.
fn current_id() -> u64 {
    YIELDER.with(Cell::get) as u64
}

/// The running thread's `Thread` object, or `Undef` on a main thread that has
/// none yet.
pub(super) fn current() -> Value {
    CURRENT.with(|c| c.borrow().clone())
}

/// Record the main thread's `Thread` object.
pub(super) fn set_current(v: Value) {
    MAIN.with(|m| *m.borrow_mut() = v.clone());
    CURRENT.with(|c| *c.borrow_mut() = v);
}

/// The state of the running thread that lives outside its own stack and VM,
/// put away while others run.
struct Suspended {
    pending: Option<Value>,
}

impl Suspended {
    fn leave(vm: &mut VM) -> Self {
        GLOBALS.with(|g| *g.borrow_mut() = std::mem::take(&mut vm.globals));
        Self {
            pending: PENDING.with(|p| p.borrow_mut().take()),
        }
    }

    fn enter(self, vm: &mut VM) {
        vm.globals = GLOBALS.with(|g| std::mem::take(&mut *g.borrow_mut()));
        PENDING.with(|p| *p.borrow_mut() = self.pending);
        SLICE_END.with(|s| s.set(Some(Instant::now() + SLICE)));
        if is_over() {
            vm.request_halt();
        }
    }
}

/// A VM on the program, set up as the main thread's is.
fn thread_vm() -> VM {
    if let Some(vm) = VMS.with(|v| v.borrow_mut().pop()) {
        return vm;
    }
    let mut vm = VM::new(CHUNK.with(|c| c.borrow().clone()).unwrap_or_default());
    super::install(&mut vm);
    vm.set_numeric_hook(std::sync::Arc::new(super::numeric_hook));
    vm.enable_tracing_jit();
    vm.globals.clear();
    vm
}

/// Start a thread that calls `run`; `object` is its `java.lang.Thread`. It
/// first runs when the starting thread next gives way.
pub(super) fn spawn(vm: &mut VM, object: Value, run: Value, daemon: bool) {
    CHUNK.with(|c| {
        c.borrow_mut().get_or_insert_with(|| vm.chunk.clone());
    });
    READY.with(|r| {
        r.borrow_mut().push_back(Thread {
            body: Body::New(run),
            object,
            daemon,
            yielder: std::ptr::null(),
        })
    });
    progress();
}

/// The coroutine that calls `run` on a VM of its own.
fn coroutine(run: Value) -> Result<Coroutine<(), (), ()>, Fault> {
    let stack = match STACKS.with(|s| s.borrow_mut().pop()) {
        Some(s) => s,
        None => DefaultStack::new(STACK_BYTES).map_err(|_| {
            Fault::internal("javars: unable to create native thread: possibly out of memory")
        })?,
    };
    // Boxed: what the coroutine captures is copied through its initial frame,
    // which corosensei bounds.
    let mut own = Box::new(thread_vm());
    Ok(Coroutine::with_stack(
        stack,
        move |yielder: &Yielder<(), ()>, ()| {
            YIELDER.with(|y| y.set(yielder));
            own.globals = GLOBALS.with(|g| std::mem::take(&mut *g.borrow_mut()));
            SLICE_END.with(|s| s.set(Some(Instant::now() + SLICE)));
            invoke_closure(&mut own, &run, &[]);
            GLOBALS.with(|g| *g.borrow_mut() = std::mem::take(&mut own.globals));
            if !is_over() {
                own.stack.clear();
                VMS.with(|v| v.borrow_mut().push(*own));
            }
        },
    ))
}

/// Resume each started thread once. Called on the main thread's stack, with
/// the globals already handed over.
fn run_round() {
    for _ in 0..READY.with(|r| r.borrow().len()) {
        let Some(mut t) = READY.with(|r| r.borrow_mut().pop_front()) else {
            break;
        };
        let mut body = match t.body {
            Body::Running(body) => body,
            Body::New(run) => match coroutine(run) {
                Ok(body) => body,
                Err(f) => {
                    FFI_ERROR.with(|e| *e.borrow_mut() = Some(f.msg));
                    break;
                }
            },
        };
        YIELDER.with(|y| y.set(t.yielder));
        CURRENT.with(|c| *c.borrow_mut() = t.object.clone());
        let result = body.resume(());
        t.yielder = YIELDER.with(|y| y.replace(std::ptr::null()));
        PENDING.with(|p| p.borrow_mut().take());
        match result {
            CoroutineResult::Return(()) => {
                STACKS.with(|s| s.borrow_mut().push(body.into_stack()));
                progress();
            }
            CoroutineResult::Yield(()) => {
                t.body = Body::Running(body);
                READY.with(|r| r.borrow_mut().push_back(t));
            }
        }
        if is_over() {
            break;
        }
    }
    CURRENT.with(|c| *c.borrow_mut() = MAIN.with(|m| m.borrow().clone()));
}

/// Give way to the other threads. Returns once this one is resumed; a caller
/// that waits for a condition tests it again and parks again.
pub(super) fn park(vm: &mut VM) {
    if is_over() {
        vm.request_halt();
        return;
    }
    let yielder = YIELDER.with(Cell::get);
    let state = Suspended::leave(vm);
    if yielder.is_null() {
        let before = PROGRESS.with(Cell::get);
        run_round();
        idle(before);
    } else {
        // SAFETY: the yielder belongs to the coroutine this call runs on, so
        // it outlives the call.
        unsafe { (*yielder).suspend(()) };
    }
    state.enter(vm);
}

/// After a round of the threads: when nothing moved since `before`, sleep until
/// a sleeper is due rather than spin, at most [`IDLE_MAX`] at a time (what the
/// program waits for may be outside it, such as a clock it reads itself).
fn idle(before: u64) {
    if PROGRESS.with(Cell::get) != before {
        IDLE.with(|i| i.set(Duration::ZERO));
        return;
    }
    let nap = IDLE.with(|i| {
        let next = (i.get() * 2).clamp(Duration::from_micros(20), IDLE_MAX);
        i.replace(next)
    });
    let due = SLEEPERS.with(|s| s.borrow().iter().min().copied());
    let nap = due.map_or(nap, |d| {
        nap.min(d.saturating_duration_since(Instant::now()))
    });
    if !nap.is_zero() {
        std::thread::sleep(nap);
    }
}

/// Give way if this thread's time slice is used up.
pub(super) fn tick(vm: &mut VM) {
    if READY.with(|r| r.borrow().is_empty()) && on_main() {
        return;
    }
    let now = Instant::now();
    match SLICE_END.with(Cell::get) {
        Some(end) if now < end => {}
        Some(_) => {
            // A thread that used its slice up was working, not waiting.
            progress();
            park(vm);
        }
        None => SLICE_END.with(|s| s.set(Some(now + SLICE))),
    }
}

/// `Thread.sleep`: wait until `nanos` from now, or until `interrupted()` holds.
/// Sleepers wake in the order of their deadlines.
pub(super) fn sleep(vm: &mut VM, nanos: i64, wakes: &dyn Fn() -> bool) {
    let until = Instant::now() + Duration::from_nanos(nanos.max(0) as u64);
    SLEEPERS.with(|s| s.borrow_mut().push(until));
    loop {
        park(vm);
        let first = SLEEPERS.with(|s| s.borrow().iter().all(|d| *d >= until));
        if (first && Instant::now() >= until) || wakes() || is_over() {
            break;
        }
    }
    SLEEPERS.with(|s| {
        let mut s = s.borrow_mut();
        if let Some(i) = s.iter().position(|d| *d == until) {
            s.swap_remove(i);
        }
    });
    progress();
}

/// `monitorenter`, waiting while another thread holds the monitor.
pub(super) fn monitor_enter(vm: &mut VM, on: &Value) -> Result<(), Fault> {
    if matches!(on, Value::Undef) {
        return Err(Fault::java(
            "NullPointerException",
            "Cannot enter synchronized block because the monitor is null".to_string(),
        ));
    }
    acquire(vm, monitor_key(on), 1);
    Ok(())
}

fn acquire(vm: &mut VM, key: MonitorKey, depth: u32) {
    let me = current_id();
    loop {
        let taken = MONITORS.with(|m| {
            let mut m = m.borrow_mut();
            let mon = m.entry(key).or_default();
            match mon.owner {
                Some(o) if o != me => false,
                _ => {
                    mon.owner = Some(me);
                    mon.depth += depth;
                    true
                }
            }
        });
        if taken || is_over() {
            return;
        }
        park(vm);
    }
}

/// `monitorexit`. Harmless on a monitor this thread does not hold: a region
/// whose monitor was `null` leaves through its `finally` too.
pub(super) fn monitor_exit(on: &Value) {
    let key = monitor_key(on);
    let me = current_id();
    MONITORS.with(|m| {
        let mut m = m.borrow_mut();
        let Some(mon) = m.get_mut(&key).filter(|mon| mon.owner == Some(me)) else {
            return;
        };
        mon.depth -= 1;
        if mon.depth == 0 {
            m.remove(&key);
        }
    });
    progress();
}

/// Release a monitor however often it is held, for `Object.wait`; the answer is
/// that count, for [`monitor_retake`], or 0 when this thread does not hold it.
pub(super) fn monitor_release(on: &Value) -> u32 {
    let me = current_id();
    let depth = MONITORS.with(|m| {
        let mut m = m.borrow_mut();
        let key = monitor_key(on);
        match m.get(&key) {
            Some(mon) if mon.owner == Some(me) => m.remove(&key).map_or(0, |mon| mon.depth),
            _ => 0,
        }
    });
    progress();
    depth
}

/// Hold a monitor `depth` times over again after [`monitor_release`].
pub(super) fn monitor_retake(vm: &mut VM, on: &Value, depth: u32) {
    acquire(vm, monitor_key(on), depth);
}

/// Whether the running thread holds `on`'s monitor (`Thread.holdsLock`).
pub(super) fn holds(on: &Value) -> bool {
    let me = current_id();
    MONITORS.with(|m| {
        m.borrow()
            .get(&monitor_key(on))
            .is_some_and(|mon| mon.owner == Some(me))
    })
}

/// Register a shutdown hook; `false` if that thread is one already.
pub(super) fn hook(thread: Value, body: Value) -> bool {
    HOOKS.with(|h| {
        let mut h = h.borrow_mut();
        let fresh = !h
            .iter()
            .any(|(t, _)| monitor_key(t) == monitor_key(&thread));
        if fresh {
            h.push((thread, body));
        }
        fresh
    })
}

/// Withdraw a shutdown hook; `false` if the thread is not one.
pub(super) fn unhook(thread: &Value) -> bool {
    HOOKS.with(|h| {
        let mut h = h.borrow_mut();
        let before = h.len();
        h.retain(|(t, _)| monitor_key(t) != monitor_key(thread));
        h.len() < before
    })
}

/// Run the shutdown hooks, however the program ended, then leave its status and
/// its failure as they were.
pub fn shut_down(vm: &mut VM) {
    let hooks = HOOKS.with(|h| std::mem::take(&mut *h.borrow_mut()));
    if hooks.is_empty() {
        return;
    }
    let status = EXIT_CODE.with(Cell::take);
    let failure = FFI_ERROR.with(|e| e.borrow_mut().take());
    abandon();
    for (thread, body) in hooks {
        spawn(vm, thread, body, false);
    }
    drain(vm);
    if status.is_some() {
        EXIT_CODE.with(|c| c.set(status));
    }
    if failure.is_some() {
        FFI_ERROR.with(|e| *e.borrow_mut() = failure);
    }
}

/// Run the threads still going when `main` returned or died of an exception,
/// as the JVM does before it exits; daemon threads do not hold it.
pub fn drain(vm: &mut VM) {
    if READY.with(|r| r.borrow().is_empty()) {
        return;
    }
    // An uncaught exception ends the main thread only. Its report is already
    // composed; the program carries on until its other threads are done.
    let died = FFI_ERROR.with(|e| {
        let mut e = e.borrow_mut();
        match e.as_deref() {
            Some(m) if m.starts_with("Exception in thread") => e.take(),
            _ => None,
        }
    });
    while !is_over() && READY.with(|r| r.borrow().iter().any(|t| !t.daemon)) {
        let state = Suspended::leave(vm);
        let before = PROGRESS.with(Cell::get);
        run_round();
        idle(before);
        state.enter(vm);
    }
    abandon();
    if let Some(m) = died {
        FFI_ERROR.with(|e| {
            e.borrow_mut().get_or_insert(m);
        });
    }
}
