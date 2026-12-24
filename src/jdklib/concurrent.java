// java.lang.Thread and java.util.concurrent, over the coroutines of
// src/host/threads.rs. A thread runs uninterrupted between the points where it
// waits, so the state below needs no lock of its own; what blocks waits in
// `Wait$`, which lets the other threads run until its condition holds.

package java.lang;

class Wait$ {
  /** Wait until `ready` holds or `deadline` (a nanoTime, 0 for none) passes. */
  static boolean until(BooleanSupplier ready, long deadline) {
    while (!ready.getAsBoolean()) {
      if (deadline != 0L && System.nanoTime() - deadline >= 0) return false;
      Native$.park();
    }
    Native$.progress();
    return true;
  }
  /** The same, ending with InterruptedException when the thread is interrupted. */
  static boolean interruptibly(BooleanSupplier ready, long deadline) throws InterruptedException {
    Thread me = Thread.currentThread();
    me.waiting = deadline == 0L ? 1 : 2;
    boolean met = until(() -> me.interrupted || ready.getAsBoolean(), deadline);
    me.waiting = 0;
    if (me.interrupted) { me.interrupted = false; throw new InterruptedException(); }
    return met;
  }
  static long deadline(long nanos) {
    long d = System.nanoTime() + Math.max(nanos, 0L);
    return d == 0L ? 1L : d;
  }
}

class Monitor$ {
  static ArrayList<Object[]> waiters = new ArrayList<>();
  static void wait(Object on) throws InterruptedException { waitFor(on, 0L); }
  static void wait(Object on, long millis) throws InterruptedException {
    if (millis < 0) throw new IllegalArgumentException("timeout value is negative");
    waitFor(on, millis == 0 ? 0L : Wait$.deadline(millis * 1000000L));
  }
  static void waitFor(Object on, long deadline) throws InterruptedException {
    int depth = Native$.monitorRelease(on);
    if (depth == 0) throw new IllegalMonitorStateException("current thread is not owner");
    Object[] me = new Object[] { on, Boolean.FALSE };
    waiters.add(me);
    try {
      Wait$.interruptibly(() -> me[1] == Boolean.TRUE, deadline);
    } finally {
      remove(me);
      Native$.monitorRetake(on, depth);
    }
  }
  static void remove(Object[] me) {
    for (int i = 0; i < waiters.size(); i++) {
      if (waiters.get(i) == me) { waiters.remove(i); return; }
    }
  }
  static void wake(Object on, boolean all) {
    if (!Native$.holdsLock(on)) throw new IllegalMonitorStateException("current thread is not owner");
    for (int i = 0; i < waiters.size(); i++) {
      Object[] w = waiters.get(i);
      if (w[0] == on) {
        w[1] = Boolean.TRUE;
        waiters.remove(i);
        i--;
        if (!all) return;
      }
    }
  }
  static void notify(Object on) { wake(on, false); }
  static void notifyAll(Object on) { wake(on, true); }
}

enum ThreadState$ { NEW, RUNNABLE, BLOCKED, WAITING, TIMED_WAITING, TERMINATED }

interface UncaughtExceptionHandler { void uncaughtException(Thread t, Throwable e); }

class Thread implements Runnable {
  public static final int MIN_PRIORITY = 1;
  public static final int NORM_PRIORITY = 5;
  public static final int MAX_PRIORITY = 10;
  static int numbered = 0;
  static long ids = 0L;
  static UncaughtExceptionHandler defaultHandler;
  Runnable target;
  String name;
  boolean daemon;
  boolean virtual;
  int priority = 5;
  long id;
  boolean started;
  boolean finished;
  boolean interrupted;
  int waiting;
  UncaughtExceptionHandler handler;
  HashMap<Object, Object> locals = new HashMap<>();
  ThreadGroup group;

  public Thread() { this(null, null, null); }
  public Thread(Runnable target) { this(null, target, null); }
  public Thread(String name) { this(null, null, name); }
  public Thread(Runnable target, String name) { this(null, target, name); }
  public Thread(ThreadGroup group, Runnable target) { this(group, target, null); }
  public Thread(ThreadGroup group, String name) { this(group, null, name); }
  public Thread(ThreadGroup group, Runnable target, String name) {
    this.target = target;
    this.group = group;
    this.name = name == null ? "Thread-" + numbered++ : name;
    this.id = ids == 0L ? 1L : 30L + ids;
    ids++;
  }

  static Thread currentThread() {
    Object t = Native$.current();
    if (t == null) {
      long next = ids;
      ids = 0L;
      Thread main = new Thread(null, null, "main");
      ids = next == 0L ? 1L : next;
      main.started = true;
      Native$.setCurrent(main);
      return main;
    }
    return (Thread) t;
  }

  public void run() { if (target != null) target.run(); }

  public void start() {
    if (started) throw new IllegalThreadStateException();
    Thread.currentThread();
    started = true;
    Native$.spawn(this, () -> body$(), daemon);
  }

  void body$() {
    try {
      run();
    } catch (Throwable e) {
      if (handler != null) handler.uncaughtException(this, e);
      else if (defaultHandler != null) defaultHandler.uncaughtException(this, e);
      else { System.err.print("Exception in thread \"" + name + "\" "); e.printStackTrace(); }
    }
    finished = true;
  }

  public final void join() throws InterruptedException {
    Wait$.interruptibly(() -> !isRunning$(), 0L);
  }
  public final void join(long millis) throws InterruptedException {
    if (millis == 0) { join(); return; }
    Wait$.interruptibly(() -> !isRunning$(), Wait$.deadline(millis * 1000000L));
  }
  public final boolean join(Duration d) throws InterruptedException {
    return Wait$.interruptibly(() -> !isRunning$(), Wait$.deadline(d.toNanos()));
  }
  boolean isRunning$() { return started && !finished; }
  public final boolean isAlive() { if (isRunning$()) Native$.tick(); return isRunning$(); }

  static void sleep(long millis) throws InterruptedException {
    if (millis < 0) throw new IllegalArgumentException("timeout value is negative");
    sleepNanos$(millis * 1000000L);
  }
  static void sleep(long millis, int nanos) throws InterruptedException { sleepNanos$(millis * 1000000L + nanos); }
  static void sleep(Duration d) throws InterruptedException { sleepNanos$(d.toNanos()); }
  static void sleepNanos$(long nanos) throws InterruptedException {
    Thread me = currentThread();
    me.waiting = 2;
    if (!me.interrupted) Native$.sleep(nanos, me);
    me.waiting = 0;
    if (me.interrupted) { me.interrupted = false; throw new InterruptedException("sleep interrupted"); }
  }
  static void yield() { Native$.park(); Native$.progress(); }
  static void onSpinWait() { Native$.park(); }

  public void interrupt() { if (isRunning$()) { interrupted = true; Native$.progress(); } }
  public boolean isInterrupted() { return interrupted; }
  static boolean interrupted() {
    Thread me = currentThread();
    boolean was = me.interrupted;
    me.interrupted = false;
    return was;
  }

  public ThreadState$ getState() {
    if (!started) return ThreadState$.NEW;
    if (finished) return ThreadState$.TERMINATED;
    if (waiting == 1) return ThreadState$.WAITING;
    if (waiting == 2) return ThreadState$.TIMED_WAITING;
    return ThreadState$.RUNNABLE;
  }
  public final String getName() { return name; }
  public final void setName(String name) {
    if (name == null) throw new NullPointerException("name cannot be null");
    this.name = name;
  }
  public final boolean isDaemon() { return daemon; }
  public final void setDaemon(boolean on) {
    if (isRunning$()) throw new IllegalThreadStateException();
    daemon = on;
  }
  public final int getPriority() { return priority; }
  public final void setPriority(int p) {
    if (p > MAX_PRIORITY || p < MIN_PRIORITY) throw new IllegalArgumentException();
    priority = p;
  }
  public final long threadId() { return id; }
  public long getId() { return id; }
  public final boolean isVirtual() { return virtual; }
  public final ThreadGroup getThreadGroup() { return finished ? null : group == null ? ThreadGroup.MAIN : group; }
  public UncaughtExceptionHandler getUncaughtExceptionHandler() { return handler; }
  public void setUncaughtExceptionHandler(UncaughtExceptionHandler h) { handler = h; }
  static void setDefaultUncaughtExceptionHandler(UncaughtExceptionHandler h) { defaultHandler = h; }
  static UncaughtExceptionHandler getDefaultUncaughtExceptionHandler() { return defaultHandler; }
  static boolean holdsLock(Object o) { return Native$.holdsLock(o); }
  static int activeCount() { return 1; }
  static ThreadBuilder$ ofVirtual() { return new ThreadBuilder$(true); }
  static ThreadBuilder$ ofPlatform() { return new ThreadBuilder$(false); }
  static Thread startVirtualThread(Runnable r) { return ofVirtual().start(r); }
  public String toString() {
    if (virtual) return "VirtualThread[#" + id + (name.isEmpty() ? "" : "," + name) + "]/runnable";
    return "Thread[#" + id + "," + name + "," + priority + "," + (finished ? "" : getThreadGroup().getName()) + "]";
  }
}

class ThreadGroup {
  static final ThreadGroup MAIN = new ThreadGroup("main");
  String name;
  public ThreadGroup(String name) { this.name = name; }
  public ThreadGroup(ThreadGroup parent, String name) { this.name = name; }
  public final String getName() { return name; }
}

class ThreadBuilder$ {
  boolean virtual;
  boolean daemon;
  String name;
  long counter = -1L;
  UncaughtExceptionHandler handler;
  ThreadBuilder$(boolean virtual) { this.virtual = virtual; this.daemon = virtual; }
  public ThreadBuilder$ name(String n) { name = n; return this; }
  public ThreadBuilder$ name(String n, long start) { name = n; counter = start; return this; }
  public ThreadBuilder$ daemon() { daemon = true; return this; }
  public ThreadBuilder$ daemon(boolean on) { daemon = on; return this; }
  public ThreadBuilder$ uncaughtExceptionHandler(UncaughtExceptionHandler h) { handler = h; return this; }
  public Thread unstarted(Runnable r) {
    String n = name == null ? (virtual ? "" : null) : counter < 0 ? name : name + counter++;
    Thread t = new Thread(null, r, n);
    t.virtual = virtual;
    t.daemon = daemon;
    t.handler = handler;
    return t;
  }
  public Thread start(Runnable r) { Thread t = unstarted(r); t.start(); return t; }
  public ThreadFactory factory() { return r -> unstarted(r); }
}

class ThreadLocal<T> {
  Supplier<T> initial;
  public ThreadLocal() { }
  static <S> ThreadLocal<S> withInitial(Supplier<S> s) { ThreadLocal<S> t = new ThreadLocal<>(); t.initial = s; return t; }
  protected T initialValue() { return initial == null ? null : initial.get(); }
  public T get() {
    HashMap<Object, Object> m = Thread.currentThread().locals;
    if (!m.containsKey(this)) m.put(this, initialValue());
    return (T) m.get(this);
  }
  public void set(T v) { Thread.currentThread().locals.put(this, v); }
  public void remove() { Thread.currentThread().locals.remove(this); }
}

class InheritableThreadLocal<T> extends ThreadLocal<T> {
  public InheritableThreadLocal() { }
}

package java.util.concurrent;

interface ThreadFactory { Thread newThread(Runnable r); }

enum TimeUnit {
  NANOSECONDS(1L), MICROSECONDS(1000L), MILLISECONDS(1000000L), SECONDS(1000000000L),
  MINUTES(60000000000L), HOURS(3600000000000L), DAYS(86400000000000L);
  final long scale;
  TimeUnit(long scale) { this.scale = scale; }
  long to$(long d, long unit) {
    if (scale == unit) return d;
    if (scale < unit) return d / (unit / scale);
    long r = scale / unit;
    long m = Long.MAX_VALUE / r;
    return d > m ? Long.MAX_VALUE : d < -m ? Long.MIN_VALUE : d * r;
  }
  public long convert(long d, TimeUnit from) { return from.to$(d, scale); }
  public long convert(Duration d) { return NANOSECONDS.to$(d.toNanos(), scale); }
  public long toNanos(long d) { return to$(d, 1L); }
  public long toMicros(long d) { return to$(d, 1000L); }
  public long toMillis(long d) { return to$(d, 1000000L); }
  public long toSeconds(long d) { return to$(d, 1000000000L); }
  public long toMinutes(long d) { return to$(d, 60000000000L); }
  public long toHours(long d) { return to$(d, 3600000000000L); }
  public long toDays(long d) { return to$(d, 86400000000000L); }
  public void sleep(long d) throws InterruptedException { if (d > 0) Thread.sleepNanos$(toNanos(d)); }
}

interface Executor { void execute(Runnable r); }

interface Future<V> {
  boolean cancel(boolean mayInterrupt);
  boolean isCancelled();
  boolean isDone();
  V get() throws InterruptedException, ExecutionException;
  V get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException;
  default V resultNow() {
    if (!isDone()) throw new IllegalStateException("Task has not completed");
    if (isCancelled()) throw new IllegalStateException("Task was cancelled");
    try { return get(); }
    catch (InterruptedException e) { throw new IllegalStateException("Task has not completed"); }
    catch (ExecutionException e) { throw new IllegalStateException("Task completed with exception"); }
  }
}

interface RunnableFuture<V> extends Runnable, Future<V> { }
interface Delayed { long getDelay(TimeUnit unit); int compareTo(Object other); }
interface ScheduledFuture<V> extends Future<V>, Delayed { }

class FutureTask<V> implements RunnableFuture<V> {
  Callable<V> task;
  V result;
  Throwable failure;
  int state;
  Thread runner;
  public FutureTask(Callable<V> c) { if (c == null) throw new NullPointerException(); task = c; }
  public FutureTask(Runnable r, V result) { if (r == null) throw new NullPointerException(); task = () -> { r.run(); return result; }; }
  public void run() {
    if (state != 0) return;
    runner = Thread.currentThread();
    try {
      V v = task.call();
      if (state == 0) { result = v; state = 1; }
    } catch (Throwable e) {
      if (state == 0) { failure = e; state = 2; }
    }
    runner = null;
    Native$.progress();
    done();
  }
  protected void done() { }
  public boolean cancel(boolean mayInterrupt) {
    if (state != 0) return false;
    state = 3;
    if (mayInterrupt && runner != null) runner.interrupt();
    Native$.progress();
    done();
    return true;
  }
  public boolean isCancelled() { return state == 3; }
  public boolean isDone() { if (state == 0) Native$.tick(); return state != 0; }
  public V get() throws InterruptedException, ExecutionException {
    Wait$.interruptibly(() -> state != 0, 0L);
    return report$();
  }
  public V get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
    if (!Wait$.interruptibly(() -> state != 0, Wait$.deadline(unit.toNanos(timeout)))) throw new TimeoutException();
    return report$();
  }
  V report$() throws ExecutionException {
    if (state == 3) throw new CancellationException();
    if (state == 2) throw new ExecutionException(failure);
    return result;
  }
}

class ScheduledTask$<V> extends FutureTask<V> implements ScheduledFuture<V> {
  long due;
  long period;
  long order;
  static long orders = 0L;
  ScheduledThreadPoolExecutor pool;
  ScheduledTask$(ScheduledThreadPoolExecutor pool, Callable<V> c, long due, long period) {
    super(c);
    this.pool = pool;
    this.due = due;
    this.period = period;
    this.order = orders++;
  }
  public long getDelay(TimeUnit unit) { return unit.convert(due - System.nanoTime(), TimeUnit.NANOSECONDS); }
  public int compareTo(Object other) {
    ScheduledTask$ o = (ScheduledTask$) other;
    return due != o.due ? Long.compare(due, o.due) : Long.compare(order, o.order);
  }
  public void run() {
    if (period == 0L) { super.run(); return; }
    if (state != 0) return;
    try {
      task.call();
    } catch (Throwable e) {
      failure = e;
      state = 2;
      return;
    }
    due = period > 0 ? due + period : System.nanoTime() - period;
    if (state == 0 && !pool.isShutdown()) pool.delayed.add(this);
  }
}

interface ExecutorService extends Executor, AutoCloseable {
  void shutdown();
  List<Runnable> shutdownNow();
  boolean isShutdown();
  boolean isTerminated();
  boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException;
  <T> Future<T> submit(Callable<T> task);
  Future<?> submit(Runnable task);
  <T> Future<T> submit(Runnable task, T result);
  <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException;
  <T> T invokeAny(Collection<? extends Callable<T>> tasks) throws InterruptedException, ExecutionException;
  void close();
}

interface ScheduledExecutorService extends ExecutorService {
  ScheduledFuture<?> schedule(Runnable r, long delay, TimeUnit unit);
  <V> ScheduledFuture<V> schedule(Callable<V> c, long delay, TimeUnit unit);
  ScheduledFuture<?> scheduleAtFixedRate(Runnable r, long initial, long period, TimeUnit unit);
  ScheduledFuture<?> scheduleWithFixedDelay(Runnable r, long initial, long delay, TimeUnit unit);
}

abstract class AbstractExecutorService implements ExecutorService {
  public <T> Future<T> submit(Callable<T> task) { FutureTask<T> f = new FutureTask<>(task); execute(f); return f; }
  public Future<?> submit(Runnable task) { FutureTask<Object> f = new FutureTask<>(task, null); execute(f); return f; }
  public <T> Future<T> submit(Runnable task, T result) { FutureTask<T> f = new FutureTask<>(task, result); execute(f); return f; }
  public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks) throws InterruptedException {
    List<Future<T>> out = new ArrayList<>();
    for (Callable<T> c : tasks) { FutureTask<T> f = new FutureTask<>(c); out.add(f); execute(f); }
    for (Future<T> f : out) { FutureTask<T> t = (FutureTask<T>) f; Wait$.interruptibly(() -> t.state != 0, 0L); }
    return out;
  }
  public <T> List<Future<T>> invokeAll(Collection<? extends Callable<T>> tasks, long timeout, TimeUnit unit) throws InterruptedException {
    long deadline = Wait$.deadline(unit.toNanos(timeout));
    List<Future<T>> out = new ArrayList<>();
    for (Callable<T> c : tasks) { FutureTask<T> f = new FutureTask<>(c); out.add(f); execute(f); }
    for (Future<T> f : out) {
      FutureTask<T> t = (FutureTask<T>) f;
      if (!Wait$.interruptibly(() -> t.state != 0, deadline)) t.cancel(true);
    }
    return out;
  }
  public <T> T invokeAny(Collection<? extends Callable<T>> tasks) throws InterruptedException, ExecutionException {
    if (tasks.isEmpty()) throw new IllegalArgumentException();
    ExecutionException last = null;
    List<Future<T>> out = new ArrayList<>();
    for (Callable<T> c : tasks) out.add(submit(c));
    while (true) {
      boolean pending = false;
      for (Future<T> f : out) {
        FutureTask<T> t = (FutureTask<T>) f;
        if (t.state == 0) { pending = true; continue; }
        if (t.state != 1) { try { t.get(); } catch (ExecutionException e) { last = e; } continue; }
        for (Future<T> o : out) o.cancel(true);
        return t.result;
      }
      if (!pending) throw last;
      Native$.park();
    }
  }
  public void close() {
    shutdown();
    boolean interrupted = false;
    while (!isTerminated()) {
      try { awaitTermination(1L, TimeUnit.DAYS); } catch (InterruptedException e) { shutdownNow(); interrupted = true; }
    }
    if (interrupted) Thread.currentThread().interrupt();
  }
}

interface RejectedExecutionHandler { void rejectedExecution(Runnable r, ThreadPoolExecutor pool); }

class ThreadPoolExecutor extends AbstractExecutorService {
  static int pools = 0;
  int core;
  int max;
  long keepAlive;
  int workers;
  int active;
  int idle;
  int largest;
  long completed;
  boolean shutdown;
  boolean stopped;
  BlockingQueue<Runnable> queue;
  ArrayList<Thread> threads = new ArrayList<>();
  ThreadFactory factory;
  RejectedExecutionHandler rejection;
  public ThreadPoolExecutor(int core, int max, long keepAlive, TimeUnit unit, BlockingQueue<Runnable> queue) {
    this(core, max, keepAlive, unit, queue, Executors.defaultThreadFactory(), null);
  }
  public ThreadPoolExecutor(int core, int max, long keepAlive, TimeUnit unit, BlockingQueue<Runnable> queue, ThreadFactory factory) {
    this(core, max, keepAlive, unit, queue, factory, null);
  }
  public ThreadPoolExecutor(int core, int max, long keepAlive, TimeUnit unit, BlockingQueue<Runnable> queue, RejectedExecutionHandler rejection) {
    this(core, max, keepAlive, unit, queue, Executors.defaultThreadFactory(), rejection);
  }
  public ThreadPoolExecutor(int core, int max, long keepAlive, TimeUnit unit, BlockingQueue<Runnable> queue, ThreadFactory factory, RejectedExecutionHandler rejection) {
    if (core < 0 || max <= 0 || max < core || keepAlive < 0) throw new IllegalArgumentException();
    this.core = core;
    this.max = max;
    this.keepAlive = unit.toNanos(keepAlive);
    this.queue = queue;
    this.factory = factory;
    this.rejection = rejection;
  }
  public void execute(Runnable r) {
    if (r == null) throw new NullPointerException();
    if (shutdown) { reject$(r); return; }
    if (workers < core) { add$(r); return; }
    // A direct hand-off needs a worker already waiting for it.
    boolean queued = queue instanceof SynchronousQueue ? idle > queue.size() && queue.add(r) : queue.offer(r);
    if (queued) {
      if (workers == 0) add$(null);
    } else if (workers < max) {
      add$(r);
    } else {
      reject$(r);
    }
  }
  void reject$(Runnable r) {
    if (rejection != null) { rejection.rejectedExecution(r, this); return; }
    throw new RejectedExecutionException("Task " + r + " rejected from " + this);
  }
  void add$(Runnable first) {
    workers++;
    largest = Math.max(largest, workers);
    Thread t = factory.newThread(() -> work$(first));
    threads.add(t);
    t.start();
  }
  Runnable next$() {
    if (stopped) return null;
    if (queue.isEmpty() && !shutdown) {
      idle++;
      long deadline = workers > core ? Wait$.deadline(keepAlive) : 0L;
      Wait$.until(() -> shutdown || !queue.isEmpty(), deadline);
      idle--;
      Thread.currentThread().interrupted = false;
    }
    return stopped ? null : queue.poll();
  }
  void work$(Runnable first) {
    Runnable r = first;
    Thread me = Thread.currentThread();
    try {
      while (r != null || (r = next$()) != null) {
        active++;
        try {
          beforeExecute(me, r);
          Throwable thrown = null;
          try { r.run(); } catch (Throwable e) { thrown = e; throw e; } finally { afterExecute(r, thrown); }
        } finally { active--; completed++; }
        r = null;
      }
    } finally {
      workers--;
      threads.remove(me);
      if (!shutdown && (workers < core || (workers == 0 && !queue.isEmpty())) && r != null) add$(null);
      if (shutdown && workers == 0) terminated();
      Native$.progress();
    }
  }
  protected void beforeExecute(Thread t, Runnable r) { }
  protected void afterExecute(Runnable r, Throwable e) { }
  protected void terminated() { }
  public void shutdown() { shutdown = true; Native$.progress(); }
  public List<Runnable> shutdownNow() {
    shutdown = true;
    stopped = true;
    List<Runnable> left = new ArrayList<>(queue);
    queue.clear();
    for (Thread t : new ArrayList<>(threads)) t.interrupt();
    Native$.progress();
    return left;
  }
  public boolean isShutdown() { return shutdown; }
  public boolean isTerminated() { if (workers > 0) Native$.tick(); return shutdown && workers == 0; }
  public boolean isTerminating() { return shutdown && workers > 0; }
  public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
    return Wait$.interruptibly(() -> shutdown && workers == 0, Wait$.deadline(Math.min(unit.toNanos(timeout), 1L << 61)));
  }
  public int getPoolSize() { return workers; }
  public int getCorePoolSize() { return core; }
  public void setCorePoolSize(int n) { core = n; }
  public int getMaximumPoolSize() { return max; }
  public void setMaximumPoolSize(int n) { max = n; }
  public int getActiveCount() { return active; }
  public int getLargestPoolSize() { return largest; }
  public long getCompletedTaskCount() { return completed; }
  public long getTaskCount() { return completed + active + queue.size(); }
  public BlockingQueue<Runnable> getQueue() { return queue; }
  public void allowCoreThreadTimeOut(boolean on) { }
  public void setRejectedExecutionHandler(RejectedExecutionHandler h) { rejection = h; }
  public String toString() {
    String state = !shutdown ? "Running" : workers == 0 ? "Terminated" : "Shutting down";
    return Native$.identityString(this) + "[" + state + ", pool size = " + workers + ", active threads = " + active
      + ", queued tasks = " + queue.size() + ", completed tasks = " + completed + "]";
  }
}

class AbortPolicy implements RejectedExecutionHandler {
  public AbortPolicy() { }
  public void rejectedExecution(Runnable r, ThreadPoolExecutor pool) { throw new RejectedExecutionException("Task " + r + " rejected from " + pool); }
}

class CallerRunsPolicy implements RejectedExecutionHandler {
  public CallerRunsPolicy() { }
  public void rejectedExecution(Runnable r, ThreadPoolExecutor pool) { if (!pool.isShutdown()) r.run(); }
}

class DiscardPolicy implements RejectedExecutionHandler {
  public DiscardPolicy() { }
  public void rejectedExecution(Runnable r, ThreadPoolExecutor pool) { }
}

class DiscardOldestPolicy implements RejectedExecutionHandler {
  public DiscardOldestPolicy() { }
  public void rejectedExecution(Runnable r, ThreadPoolExecutor pool) { if (!pool.isShutdown()) { pool.getQueue().poll(); pool.execute(r); } }
}

class ScheduledThreadPoolExecutor extends ThreadPoolExecutor implements ScheduledExecutorService {
  PriorityQueue<ScheduledTask$> delayed = new PriorityQueue<>((a, b) -> a.compareTo(b));
  public ScheduledThreadPoolExecutor(int core) { super(core, Integer.MAX_VALUE, 0L, TimeUnit.NANOSECONDS, new LinkedBlockingQueue<>()); }
  public ScheduledThreadPoolExecutor(int core, ThreadFactory f) { super(core, Integer.MAX_VALUE, 0L, TimeUnit.NANOSECONDS, new LinkedBlockingQueue<>(), f); }
  public void execute(Runnable r) { schedule(r, 0L, TimeUnit.NANOSECONDS); }
  public <T> Future<T> submit(Callable<T> task) { return schedule(task, 0L, TimeUnit.NANOSECONDS); }
  public Future<?> submit(Runnable task) { return schedule(task, 0L, TimeUnit.NANOSECONDS); }
  <V> ScheduledFuture<V> add$(Callable<V> c, long delay, long period, TimeUnit unit) {
    ScheduledTask$<V> t = new ScheduledTask$<>(this, c, System.nanoTime() + unit.toNanos(Math.max(delay, 0L)), period);
    if (shutdown) { reject$(t); return t; }
    delayed.add(t);
    if (workers < Math.max(core, 1)) super.add$(null);
    Native$.progress();
    return t;
  }
  public ScheduledFuture<?> schedule(Runnable r, long delay, TimeUnit unit) { return add$(() -> { r.run(); return null; }, delay, 0L, unit); }
  public <V> ScheduledFuture<V> schedule(Callable<V> c, long delay, TimeUnit unit) { return add$(c, delay, 0L, unit); }
  public ScheduledFuture<?> scheduleAtFixedRate(Runnable r, long initial, long period, TimeUnit unit) {
    if (period <= 0L) throw new IllegalArgumentException();
    return add$(() -> { r.run(); return null; }, initial, unit.toNanos(period), unit);
  }
  public ScheduledFuture<?> scheduleWithFixedDelay(Runnable r, long initial, long delay, TimeUnit unit) {
    if (delay <= 0L) throw new IllegalArgumentException();
    return add$(() -> { r.run(); return null; }, initial, -unit.toNanos(delay), unit);
  }
  Runnable next$() {
    while (true) {
      if (stopped) return null;
      if (shutdown) delayed.removeIf(t -> t.period != 0L);
      delayed.removeIf(t -> t.state == 3);
      ScheduledTask$ head = delayed.peek();
      if (head == null && shutdown) return null;
      if (head != null) {
        long left = head.due - System.nanoTime();
        if (left <= 0L) return delayed.poll();
        Native$.sleep(Math.min(left, 1000000L), Thread.currentThread());
      } else {
        Native$.park();
      }
    }
  }
  public List<Runnable> shutdownNow() {
    List<Runnable> left = new ArrayList<>();
    while (!delayed.isEmpty()) left.add(delayed.poll());
    super.shutdownNow();
    return left;
  }
}

class DefaultThreadFactory$ implements ThreadFactory {
  static int pools = 1;
  String prefix = "pool-" + pools++ + "-thread-";
  int next = 1;
  public Thread newThread(Runnable r) { return new Thread(null, r, prefix + next++); }
}

class PerTaskExecutor$ extends AbstractExecutorService {
  ThreadFactory factory;
  int live;
  boolean shutdown;
  ArrayList<Thread> threads = new ArrayList<>();
  PerTaskExecutor$(ThreadFactory f) { factory = f; }
  public void execute(Runnable r) {
    if (shutdown) throw new RejectedExecutionException();
    live++;
    Thread t = factory.newThread(() -> { try { r.run(); } finally { live--; Native$.progress(); } });
    threads.add(t);
    t.start();
  }
  public void shutdown() { shutdown = true; }
  public List<Runnable> shutdownNow() { shutdown = true; for (Thread t : threads) t.interrupt(); return new ArrayList<>(); }
  public boolean isShutdown() { return shutdown; }
  public boolean isTerminated() { if (live > 0) Native$.tick(); return shutdown && live == 0; }
  public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
    return Wait$.interruptibly(() -> shutdown && live == 0, Wait$.deadline(Math.min(unit.toNanos(timeout), 1L << 61)));
  }
}

class Executors {
  static ExecutorService newFixedThreadPool(int n) { return new ThreadPoolExecutor(n, n, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>()); }
  static ExecutorService newFixedThreadPool(int n, ThreadFactory f) { return new ThreadPoolExecutor(n, n, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), f); }
  static ExecutorService newSingleThreadExecutor() { return newFixedThreadPool(1); }
  static ExecutorService newSingleThreadExecutor(ThreadFactory f) { return newFixedThreadPool(1, f); }
  static ExecutorService newCachedThreadPool() { return new ThreadPoolExecutor(0, Integer.MAX_VALUE, 60L, TimeUnit.SECONDS, new SynchronousQueue<>()); }
  static ExecutorService newCachedThreadPool(ThreadFactory f) { return new ThreadPoolExecutor(0, Integer.MAX_VALUE, 60L, TimeUnit.SECONDS, new SynchronousQueue<>(), f); }
  static ExecutorService newWorkStealingPool() { return new ForkJoinPool(); }
  static ExecutorService newWorkStealingPool(int n) { return new ForkJoinPool(n); }
  static ExecutorService newVirtualThreadPerTaskExecutor() { return new PerTaskExecutor$(Thread.ofVirtual().factory()); }
  static ExecutorService newThreadPerTaskExecutor(ThreadFactory f) { return new PerTaskExecutor$(f); }
  static ScheduledExecutorService newScheduledThreadPool(int n) { return new ScheduledThreadPoolExecutor(n); }
  static ScheduledExecutorService newScheduledThreadPool(int n, ThreadFactory f) { return new ScheduledThreadPoolExecutor(n, f); }
  static ScheduledExecutorService newSingleThreadScheduledExecutor() { return new ScheduledThreadPoolExecutor(1); }
  static ScheduledExecutorService newSingleThreadScheduledExecutor(ThreadFactory f) { return new ScheduledThreadPoolExecutor(1, f); }
  static ThreadFactory defaultThreadFactory() { return new DefaultThreadFactory$(); }
  static <T> Callable<T> callable(Runnable r, T result) { return () -> { r.run(); return result; }; }
}

class ForkJoinPool extends AbstractExecutorService {
  static ForkJoinPool common;
  static int pools = 0;
  int parallelism;
  int live;
  int next = 1;
  boolean shutdown;
  String prefix;
  ArrayDeque<Runnable> queue = new ArrayDeque<>();
  public ForkJoinPool() { this(Native$.cpus()); }
  public ForkJoinPool(int parallelism) { this.parallelism = parallelism; prefix = "ForkJoinPool-" + ++pools + "-worker-"; }
  static ForkJoinPool commonPool() {
    if (common == null) {
      common = new ForkJoinPool(Math.max(Native$.cpus() - 1, 1));
      pools--;
      common.prefix = "ForkJoinPool.commonPool-worker-";
    }
    return common;
  }
  static int getCommonPoolParallelism() { return commonPool().parallelism; }
  public int getParallelism() { return parallelism; }
  public void execute(Runnable r) {
    if (shutdown) throw new RejectedExecutionException();
    queue.add(r);
    if (live < parallelism) {
      live++;
      Thread t = new Thread(null, () -> {
        try { while (!queue.isEmpty()) queue.poll().run(); } finally { live--; Native$.progress(); }
      }, prefix + next++);
      t.daemon = true;
      t.start();
    }
  }
  public void execute(ForkJoinTask<?> t) { execute(() -> t.run$()); }
  public <T> T invoke(ForkJoinTask<T> t) { execute(() -> t.run$()); return t.join(); }
  public <T> ForkJoinTask<T> submit(ForkJoinTask<T> t) { execute(() -> t.run$()); return t; }
  public void shutdown() { if (this != common) shutdown = true; }
  public List<Runnable> shutdownNow() { shutdown(); return new ArrayList<>(); }
  public boolean isShutdown() { return shutdown; }
  public boolean isTerminated() { if (live > 0) Native$.tick(); return shutdown && live == 0; }
  public boolean awaitTermination(long timeout, TimeUnit unit) throws InterruptedException {
    long deadline = Wait$.deadline(Math.min(unit.toNanos(timeout), 1L << 61));
    return Wait$.interruptibly(() -> (shutdown || this == common) && live == 0, deadline) && this != common;
  }
  public boolean awaitQuiescence(long timeout, TimeUnit unit) { return Wait$.until(() -> live == 0, Wait$.deadline(unit.toNanos(timeout))); }
}

abstract class ForkJoinTask<V> implements Future<V> {
  int state;
  Throwable failure;
  protected abstract boolean exec();
  public abstract V getRawResult();
  void run$() {
    if (state != 0) return;
    state = 4;
    try { exec(); state = 1; } catch (Throwable e) { failure = e; state = 2; }
    Native$.progress();
  }
  // Forked work runs when it is joined, in the joining thread, unless a pool
  // reaches it first.
  public final ForkJoinTask<V> fork() { return this; }
  public final V join() {
    if (state == 0) run$();
    Wait$.until(() -> state != 0 && state != 4, 0L);
    if (state == 3) throw new CancellationException();
    if (state == 2) throw failure;
    return getRawResult();
  }
  public final V invoke() { return join(); }
  public final V get() throws InterruptedException, ExecutionException {
    if (state == 0) run$();
    Wait$.interruptibly(() -> state != 0 && state != 4, 0L);
    if (state == 3) throw new CancellationException();
    if (state == 2) throw new ExecutionException(failure);
    return getRawResult();
  }
  public final V get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException { return get(); }
  public boolean cancel(boolean mayInterrupt) { if (state == 0) state = 3; return state == 3; }
  public final boolean isDone() { return state != 0 && state != 4; }
  public final boolean isCancelled() { return state == 3; }
  public final boolean isCompletedNormally() { return state == 1; }
  public final boolean isCompletedAbnormally() { return state == 2 || state == 3; }
  public final Throwable getException() { return failure; }
  static void invokeAll(ForkJoinTask<?> a, ForkJoinTask<?> b) { a.join(); b.join(); }
  static void invokeAll(ForkJoinTask<?>... tasks) { for (ForkJoinTask<?> t : tasks) t.join(); }
  static <T extends ForkJoinTask<?>> Collection<T> invokeAll(Collection<T> tasks) { for (ForkJoinTask<?> t : tasks) t.join(); return tasks; }
}

abstract class RecursiveTask<V> extends ForkJoinTask<V> {
  V result;
  public RecursiveTask() { }
  protected abstract V compute();
  protected final boolean exec() { result = compute(); return true; }
  public final V getRawResult() { return result; }
}

abstract class RecursiveAction extends ForkJoinTask<Void> {
  public RecursiveAction() { }
  protected abstract void compute();
  protected final boolean exec() { compute(); return true; }
  public final Void getRawResult() { return null; }
}

interface CompletionStage<T> { CompletableFuture<T> toCompletableFuture(); }

class CompletableFuture<T> implements Future<T>, CompletionStage<T> {
  int state;
  T result;
  Throwable failure;
  ArrayList<Runnable> after = new ArrayList<>();
  public CompletableFuture() { }

  static Executor async$() { return ForkJoinPool.commonPool(); }
  static <U> CompletableFuture<U> supplyAsync(Supplier<U> s) { return supplyAsync(s, async$()); }
  static <U> CompletableFuture<U> supplyAsync(Supplier<U> s, Executor ex) {
    CompletableFuture<U> f = new CompletableFuture<>();
    ex.execute(() -> { try { f.complete(s.get()); } catch (Throwable e) { f.fail$(wrap$(e)); } });
    return f;
  }
  static CompletableFuture<Void> runAsync(Runnable r) { return runAsync(r, async$()); }
  static CompletableFuture<Void> runAsync(Runnable r, Executor ex) {
    CompletableFuture<Void> f = new CompletableFuture<>();
    ex.execute(() -> { try { r.run(); f.complete(null); } catch (Throwable e) { f.fail$(wrap$(e)); } });
    return f;
  }
  static <U> CompletableFuture<U> completedFuture(U v) { CompletableFuture<U> f = new CompletableFuture<>(); f.complete(v); return f; }
  static <U> CompletableFuture<U> completedStage(U v) { return completedFuture(v); }
  static <U> CompletableFuture<U> failedFuture(Throwable e) { CompletableFuture<U> f = new CompletableFuture<>(); f.completeExceptionally(e); return f; }
  static CompletableFuture<Void> allOf(CompletableFuture<?>... all) {
    CompletableFuture<Void> f = new CompletableFuture<>();
    int[] left = new int[] { all.length };
    if (all.length == 0) f.complete(null);
    for (CompletableFuture<?> c : all) {
      c.then$(() -> {
        if (--left[0] > 0) return;
        for (CompletableFuture<?> d : all) { if (d.state == 2) { f.fail$(wrap$(d.failure)); return; } }
        f.complete(null);
      });
    }
    return f;
  }
  static CompletableFuture<Object> anyOf(CompletableFuture<?>... all) {
    CompletableFuture<Object> f = new CompletableFuture<>();
    for (CompletableFuture<?> c : all) c.then$(() -> { if (c.state == 2) f.fail$(wrap$(c.failure)); else f.complete(c.result); });
    return f;
  }
  static Executor delayedExecutor(long delay, TimeUnit unit) {
    return r -> { Thread t = new Thread(() -> { try { unit.sleep(delay); } catch (InterruptedException e) { } r.run(); }); t.setDaemon(true); t.start(); };
  }

  static Throwable wrap$(Throwable e) { return e instanceof CompletionException ? e : new CompletionException(e); }
  boolean fail$(Throwable e) { if (state != 0) return false; failure = e; state = 2; fire$(); return true; }
  void fire$() {
    Native$.progress();
    ArrayList<Runnable> run = after;
    after = new ArrayList<>();
    for (int i = run.size() - 1; i >= 0; i--) run.get(i).run();
  }
  void then$(Runnable r) { if (state != 0) r.run(); else after.add(r); }
  /** Run `step` once this is done, on `ex` when there is one, completing the dependent `f`. */
  <U> CompletableFuture<U> chain$(Executor ex, Consumer<CompletableFuture<U>> step) {
    CompletableFuture<U> f = new CompletableFuture<>();
    Runnable run = () -> { try { step.accept(f); } catch (Throwable e) { f.fail$(wrap$(e)); } };
    then$(() -> { if (ex == null) run.run(); else ex.execute(run); });
    return f;
  }
  public boolean complete(T v) { if (state != 0) return false; result = v; state = 1; fire$(); return true; }
  public boolean completeExceptionally(Throwable e) { return fail$(e); }
  public CompletableFuture<T> completeAsync(Supplier<T> s) { async$().execute(() -> { try { complete(s.get()); } catch (Throwable e) { fail$(wrap$(e)); } }); return this; }

  public <U> CompletableFuture<U> thenApply(Function<? super T, ? extends U> g) { return this.<U>apply$(null, g); }
  public <U> CompletableFuture<U> thenApplyAsync(Function<? super T, ? extends U> g) { return this.<U>apply$(async$(), g); }
  public <U> CompletableFuture<U> thenApplyAsync(Function<? super T, ? extends U> g, Executor ex) { return this.<U>apply$(ex, g); }
  <U> CompletableFuture<U> apply$(Executor ex, Function<? super T, ? extends U> g) {
    return this.<U>chain$(ex, f -> { if (state == 2) f.fail$(wrap$(failure)); else f.complete(g.apply(result)); });
  }
  public CompletableFuture<Void> thenAccept(Consumer<? super T> g) { return accept$(null, g); }
  public CompletableFuture<Void> thenAcceptAsync(Consumer<? super T> g) { return accept$(async$(), g); }
  public CompletableFuture<Void> thenAcceptAsync(Consumer<? super T> g, Executor ex) { return accept$(ex, g); }
  CompletableFuture<Void> accept$(Executor ex, Consumer<? super T> g) {
    return this.<Void>chain$(ex, f -> { if (state == 2) f.fail$(wrap$(failure)); else { g.accept(result); f.complete(null); } });
  }
  public CompletableFuture<Void> thenRun(Runnable r) { return accept$(null, x -> r.run()); }
  public CompletableFuture<Void> thenRunAsync(Runnable r) { return accept$(async$(), x -> r.run()); }
  public CompletableFuture<Void> thenRunAsync(Runnable r, Executor ex) { return accept$(ex, x -> r.run()); }
  public <U> CompletableFuture<U> thenCompose(Function<? super T, ? extends CompletionStage<U>> g) { return this.<U>compose$(null, g); }
  public <U> CompletableFuture<U> thenComposeAsync(Function<? super T, ? extends CompletionStage<U>> g) { return this.<U>compose$(async$(), g); }
  public <U> CompletableFuture<U> thenComposeAsync(Function<? super T, ? extends CompletionStage<U>> g, Executor ex) { return this.<U>compose$(ex, g); }
  <U> CompletableFuture<U> compose$(Executor ex, Function<? super T, ? extends CompletionStage<U>> g) {
    return this.<U>chain$(ex, f -> {
      if (state == 2) { f.fail$(wrap$(failure)); return; }
      CompletionStage<U> stage = g.apply(result);
      CompletableFuture<U> n = stage.toCompletableFuture();
      n.then$(() -> { if (n.state == 2) f.fail$(wrap$(n.failure)); else f.complete(n.result); });
    });
  }
  public <U, V> CompletableFuture<V> thenCombine(CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> g) { return this.<U, V>combine$(null, other, g); }
  public <U, V> CompletableFuture<V> thenCombineAsync(CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> g) { return this.<U, V>combine$(async$(), other, g); }
  <U, V> CompletableFuture<V> combine$(Executor ex, CompletionStage<? extends U> other, BiFunction<? super T, ? super U, ? extends V> g) {
    CompletableFuture<U> o = (CompletableFuture<U>) other.toCompletableFuture();
    CompletableFuture<Void> both = allOf(this, o);
    return both.<V>chain$(ex, f -> { if (both.state == 2) f.fail$(both.failure); else f.complete(g.apply(result, o.result)); });
  }
  public <U> CompletableFuture<Void> thenAcceptBoth(CompletionStage<? extends U> other, BiConsumer<? super T, ? super U> g) {
    return this.<U, Void>combine$(null, other, (a, b) -> { g.accept(a, b); return null; });
  }
  public CompletableFuture<Void> runAfterBoth(CompletionStage<?> other, Runnable r) { return this.<Object, Void>combine$(null, (CompletionStage<Object>) other, (a, b) -> { r.run(); return null; }); }
  public <U> CompletableFuture<U> applyToEither(CompletionStage<? extends T> other, Function<? super T, U> g) {
    CompletableFuture<Object> any = anyOf(this, other.toCompletableFuture());
    return any.<U>chain$(null, f -> { if (any.state == 2) f.fail$(any.failure); else f.complete(g.apply((T) any.result)); });
  }
  public CompletableFuture<Void> acceptEither(CompletionStage<? extends T> other, Consumer<? super T> g) { return this.<Void>applyToEither(other, x -> { g.accept(x); return null; }); }
  public CompletableFuture<T> exceptionally(Function<Throwable, ? extends T> g) {
    return this.<T>chain$(null, f -> { if (state == 2) f.complete(g.apply(failure)); else f.complete(result); });
  }
  public <U> CompletableFuture<U> handle(BiFunction<? super T, Throwable, ? extends U> g) { return this.<U>chain$(null, f -> { U u = g.apply(result, failure); f.complete(u); }); }
  public <U> CompletableFuture<U> handleAsync(BiFunction<? super T, Throwable, ? extends U> g) { return this.<U>chain$(async$(), f -> { U u = g.apply(result, failure); f.complete(u); }); }
  public CompletableFuture<T> whenComplete(BiConsumer<? super T, ? super Throwable> g) { return when$(null, g); }
  public CompletableFuture<T> whenCompleteAsync(BiConsumer<? super T, ? super Throwable> g) { return when$(async$(), g); }
  CompletableFuture<T> when$(Executor ex, BiConsumer<? super T, ? super Throwable> g) {
    return this.<T>chain$(ex, f -> {
      try { g.accept(result, failure); } catch (Throwable e) { if (state != 2) throw e; }
      if (state == 2) f.fail$(wrap$(failure)); else f.complete(result);
    });
  }
  public CompletableFuture<T> orTimeout(long timeout, TimeUnit unit) { timer$(timeout, unit, () -> completeExceptionally(new TimeoutException())); return this; }
  public CompletableFuture<T> completeOnTimeout(T v, long timeout, TimeUnit unit) { timer$(timeout, unit, () -> complete(v)); return this; }
  void timer$(long timeout, TimeUnit unit, Runnable r) {
    if (state != 0) return;
    Thread t = new Thread(null, () -> { if (!Wait$.until(() -> state != 0, Wait$.deadline(unit.toNanos(timeout)))) r.run(); }, "CompletableFutureDelayScheduler");
    t.setDaemon(true);
    t.start();
  }
  public CompletableFuture<T> toCompletableFuture() { return this; }
  public CompletableFuture<T> copy() { return thenApply(x -> x); }

  public T get() throws InterruptedException, ExecutionException { Wait$.interruptibly(() -> state != 0, 0L); return report$(); }
  public T get(long timeout, TimeUnit unit) throws InterruptedException, ExecutionException, TimeoutException {
    if (!Wait$.interruptibly(() -> state != 0, Wait$.deadline(unit.toNanos(timeout)))) throw new TimeoutException();
    return report$();
  }
  T report$() throws ExecutionException {
    if (state != 2) return result;
    if (failure instanceof CancellationException) throw failure;
    Throwable c = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
    throw new ExecutionException(c);
  }
  public T join() {
    Wait$.until(() -> state != 0, 0L);
    if (state != 2) return result;
    if (failure instanceof CancellationException) throw failure;
    throw wrap$(failure);
  }
  public T getNow(T absent) { return state == 0 ? absent : join(); }
  public boolean isDone() { if (state == 0) Native$.tick(); return state != 0; }
  public boolean isCompletedExceptionally() { return state == 2; }
  public boolean isCancelled() { return state == 2 && failure instanceof CancellationException; }
  public boolean cancel(boolean mayInterrupt) { fail$(new CancellationException()); return isCancelled(); }
  public Throwable exceptionNow() { if (state != 2) throw new IllegalStateException(); return failure instanceof CompletionException ? failure.getCause() : failure; }
  public int getNumberOfDependents() { return after.size(); }
  public String toString() {
    return Native$.identityString(this) + (state == 1 ? "[Completed normally]" : state == 2 ? "[Completed exceptionally: " + failure + "]"
      : after.isEmpty() ? "[Not completed]" : "[Not completed, " + after.size() + " dependents]");
  }
}

class ExecutorCompletionService<V> {
  Executor pool;
  LinkedBlockingQueue<Future<V>> done = new LinkedBlockingQueue<>();
  public ExecutorCompletionService(Executor pool) { this.pool = pool; }
  public Future<V> submit(Callable<V> c) {
    FutureTask<V> f = new FutureTask<>(c);
    pool.execute(() -> { f.run(); done.add(f); });
    return f;
  }
  public Future<V> take() throws InterruptedException { return done.take(); }
  public Future<V> poll() { return done.poll(); }
}

class CountDownLatch {
  long count;
  public CountDownLatch(int n) { if (n < 0) throw new IllegalArgumentException("count < 0"); count = n; }
  public void countDown() { if (count > 0) count--; Native$.progress(); }
  public long getCount() { return count; }
  public void await() throws InterruptedException { Wait$.interruptibly(() -> count == 0, 0L); }
  public boolean await(long timeout, TimeUnit unit) throws InterruptedException { return Wait$.interruptibly(() -> count == 0, Wait$.deadline(unit.toNanos(timeout))); }
  public String toString() { return Native$.identityString(this) + "[Count = " + count + "]"; }
}

class CyclicBarrier {
  int parties;
  int waiting;
  int generation;
  boolean broken;
  Runnable action;
  public CyclicBarrier(int parties) { this(parties, null); }
  public CyclicBarrier(int parties, Runnable action) { if (parties <= 0) throw new IllegalArgumentException(); this.parties = parties; this.action = action; }
  public int await() throws InterruptedException, BrokenBarrierException { return await$(0L); }
  public int await(long timeout, TimeUnit unit) throws InterruptedException, BrokenBarrierException, TimeoutException {
    int left = await$(Wait$.deadline(unit.toNanos(timeout)));
    if (left < 0) throw new TimeoutException();
    return left;
  }
  int await$(long deadline) throws InterruptedException, BrokenBarrierException {
    if (broken) throw new BrokenBarrierException();
    int index = parties - ++waiting;
    int mine = generation;
    if (index == 0) {
      try { if (action != null) action.run(); } catch (Throwable e) { broken = true; Native$.progress(); throw e; }
      waiting = 0;
      generation++;
      Native$.progress();
      return 0;
    }
    try {
      if (!Wait$.interruptibly(() -> generation != mine || broken, deadline)) { broken = true; return -1; }
    } catch (InterruptedException e) { broken = true; throw e; }
    if (generation == mine) throw new BrokenBarrierException();
    return index;
  }
  public int getParties() { return parties; }
  public int getNumberWaiting() { return waiting; }
  public boolean isBroken() { return broken; }
  public void reset() { if (waiting > 0) { broken = true; Native$.progress(); Native$.park(); } waiting = 0; generation++; broken = false; }
}

class Semaphore {
  int permits;
  ArrayDeque<Object> queue = new ArrayDeque<>();
  public Semaphore(int permits) { this.permits = permits; }
  public Semaphore(int permits, boolean fair) { this.permits = permits; }
  public void acquire() throws InterruptedException { acquire(1); }
  public void acquire(int n) throws InterruptedException {
    if (n < 0) throw new IllegalArgumentException();
    Object me = new Object();
    queue.add(me);
    try { Wait$.interruptibly(() -> queue.peek() == me && permits >= n, 0L); permits -= n; } finally { queue.remove(me); }
  }
  public void acquireUninterruptibly() { Wait$.until(() -> permits >= 1, 0L); permits--; }
  public boolean tryAcquire() { return tryAcquire(1); }
  public boolean tryAcquire(int n) { if (permits < n) { Native$.tick(); return false; } permits -= n; return true; }
  public boolean tryAcquire(long timeout, TimeUnit unit) throws InterruptedException {
    if (!Wait$.interruptibly(() -> permits >= 1, Wait$.deadline(unit.toNanos(timeout)))) return false;
    permits--;
    return true;
  }
  public void release() { release(1); }
  public void release(int n) { if (n < 0) throw new IllegalArgumentException(); permits += n; Native$.progress(); }
  public int availablePermits() { return permits; }
  public int drainPermits() { int n = permits; permits = 0; return n; }
  public final boolean hasQueuedThreads() { return !queue.isEmpty(); }
  public final int getQueueLength() { return queue.size(); }
  public String toString() { return Native$.identityString(this) + "[Permits = " + permits + "]"; }
}

class Phaser {
  int parties;
  int arrived;
  int phase;
  public Phaser() { }
  public Phaser(int parties) { this.parties = parties; }
  public int register() { parties++; return phase; }
  public int bulkRegister(int n) { parties += n; return phase; }
  protected boolean onAdvance(int phase, int registered) { return registered == 0; }
  void advance$() {
    if (arrived < parties) return;
    boolean end = onAdvance(phase, parties);
    arrived = 0;
    phase = end ? phase | Integer.MIN_VALUE : phase + 1;
    Native$.progress();
  }
  public int arrive() { int p = phase; arrived++; advance$(); return p; }
  public int arriveAndDeregister() { int p = phase; parties--; advance$(); return p; }
  public int arriveAndAwaitAdvance() { int p = phase; arrived++; advance$(); return awaitAdvance(p); }
  public int awaitAdvance(int p) { if (p >= 0) Wait$.until(() -> phase != p, 0L); return phase; }
  public final int getPhase() { return phase; }
  public int getRegisteredParties() { return parties; }
  public int getArrivedParties() { return arrived; }
  public int getUnarrivedParties() { return parties - arrived; }
  public boolean isTerminated() { return phase < 0; }
}

class Exchanger<V> {
  Object[] offer;
  public Exchanger() { }
  public V exchange(V mine) throws InterruptedException {
    if (offer != null) {
      Object[] o = offer;
      offer = null;
      o[1] = mine;
      o[2] = Boolean.TRUE;
      Native$.progress();
      return (V) o[0];
    }
    Object[] o = new Object[] { mine, null, null };
    offer = o;
    Wait$.interruptibly(() -> o[2] != null, 0L);
    return (V) o[1];
  }
}

interface ConcurrentMap<K, V> extends Map<K, V> { }
interface ConcurrentNavigableMap<K, V> extends ConcurrentMap<K, V> { }

class ConcurrentHashMap<K, V> extends HashMap<K, V> implements ConcurrentMap<K, V> {
  public ConcurrentHashMap() { super(); }
  public ConcurrentHashMap(int capacity) { super(capacity + (capacity >>> 1) + 1); }
  public ConcurrentHashMap(int capacity, float load) { super(capacity); }
  public ConcurrentHashMap(int capacity, float load, int level) { super(capacity); }
  public ConcurrentHashMap(Map<? extends K, ? extends V> m) { super(m); }
  public V put(K k, V v) { if (k == null || v == null) throw new NullPointerException(); return super.put(k, v); }
  public V putIfAbsent(K k, V v) { if (k == null || v == null) throw new NullPointerException(); return super.putIfAbsent(k, v); }
  public V get(Object k) { if (k == null) throw new NullPointerException(); return super.get(k); }
  public boolean containsKey(Object k) { if (k == null) throw new NullPointerException(); return super.containsKey(k); }
  public long mappingCount() { return size(); }
  static <T> Set<T> newKeySet() { return new ConcurrentKeySet$<>(); }
  static <T> Set<T> newKeySet(int capacity) { return new ConcurrentKeySet$<>(); }
  public void forEach(long threshold, BiConsumer<? super K, ? super V> f) { super.forEach(f); }
  public <U> U reduceValues(long threshold, BiFunction<? super V, ? super V, ? extends V> f) {
    Object acc = null;
    for (V v : values()) acc = acc == null ? v : f.apply((V) acc, v);
    return (U) acc;
  }
}

class ConcurrentKeySet$<E> extends HashSet<E> {
  ConcurrentKeySet$() { super(); }
  public boolean add(E e) { if (e == null) throw new NullPointerException(); return super.add(e); }
}

class ConcurrentSkipListMap<K, V> extends TreeMap<K, V> implements ConcurrentNavigableMap<K, V> {
  public ConcurrentSkipListMap() { super(); }
  public ConcurrentSkipListMap(Comparator<? super K> c) { super(c); }
  public ConcurrentSkipListMap(Map<? extends K, ? extends V> m) { super(m); }
}

class ConcurrentSkipListSet<E> extends TreeSet<E> {
  public ConcurrentSkipListSet() { super(); }
  public ConcurrentSkipListSet(Comparator<? super E> c) { super(c); }
  public ConcurrentSkipListSet(Collection<? extends E> c) { super(c); }
}

class CopyOnWriteArrayList<E> extends ArrayList<E> {
  public CopyOnWriteArrayList() { super(); }
  public CopyOnWriteArrayList(Collection<? extends E> c) { super(c); }
  public CopyOnWriteArrayList(E[] a) { super(Arrays.asList(a)); }
  public Iterator<E> iterator() { return new ArrayList<E>(this).iterator(); }
  public boolean addIfAbsent(E e) { return !contains(e) && add(e); }
}

class CopyOnWriteArraySet<E> extends LinkedHashSet<E> {
  public CopyOnWriteArraySet() { super(); }
  public CopyOnWriteArraySet(Collection<? extends E> c) { super(c); }
}

class ConcurrentLinkedQueue<E> extends LinkedList<E> {
  public ConcurrentLinkedQueue() { super(); }
  public ConcurrentLinkedQueue(Collection<? extends E> c) { super(c); }
  public boolean add(E e) { if (e == null) throw new NullPointerException(); return super.add(e); }
  public boolean offer(E e) { if (e == null) throw new NullPointerException(); return super.add(e); }
}

class ConcurrentLinkedDeque<E> extends LinkedList<E> {
  public ConcurrentLinkedDeque() { super(); }
  public ConcurrentLinkedDeque(Collection<? extends E> c) { super(c); }
}

interface BlockingQueue<E> extends Queue<E> {
  void put(E e) throws InterruptedException;
  E take() throws InterruptedException;
  boolean offer(E e, long timeout, TimeUnit unit) throws InterruptedException;
  E poll(long timeout, TimeUnit unit) throws InterruptedException;
  int remainingCapacity();
  int drainTo(Collection<? super E> into);
  int drainTo(Collection<? super E> into, int max);
}

interface BlockingDeque<E> extends BlockingQueue<E>, Deque<E> { }
interface TransferQueue<E> extends BlockingQueue<E> { }

class LinkedBlockingQueue<E> extends LinkedList<E> implements BlockingQueue<E>, BlockingDeque<E> {
  int capacity = Integer.MAX_VALUE;
  public LinkedBlockingQueue() { super(); }
  public LinkedBlockingQueue(int capacity) { super(); if (capacity <= 0) throw new IllegalArgumentException(); this.capacity = capacity; }
  public LinkedBlockingQueue(Collection<? extends E> c) { super(c); }
  public boolean add(E e) { if (!offer(e)) throw new IllegalStateException("Queue full"); return true; }
  public boolean offer(E e) {
    if (e == null) throw new NullPointerException();
    if (super.size() >= capacity) return false;
    super.addLast(e);
    Native$.progress();
    return true;
  }
  public boolean offer(E e, long timeout, TimeUnit unit) throws InterruptedException {
    return Wait$.interruptibly(() -> size() < capacity, Wait$.deadline(unit.toNanos(timeout))) && offer(e);
  }
  public void put(E e) throws InterruptedException {
    if (e == null) throw new NullPointerException();
    Wait$.interruptibly(() -> size() < capacity, 0L);
    offer(e);
  }
  public E poll() { E e = super.pollFirst(); if (e != null) Native$.progress(); else Native$.tick(); return e; }
  public E poll(long timeout, TimeUnit unit) throws InterruptedException {
    return Wait$.interruptibly(() -> size() > 0, Wait$.deadline(unit.toNanos(timeout))) ? poll() : null;
  }
  public E take() throws InterruptedException { Wait$.interruptibly(() -> size() > 0, 0L); return poll(); }
  public E takeFirst() throws InterruptedException { return take(); }
  public E takeLast() throws InterruptedException { Wait$.interruptibly(() -> size() > 0, 0L); return super.pollLast(); }
  public void putLast(E e) throws InterruptedException { put(e); }
  public void putFirst(E e) throws InterruptedException { Wait$.interruptibly(() -> size() < capacity, 0L); super.addFirst(e); }
  public int remainingCapacity() { return capacity - size(); }
  public int drainTo(Collection<? super E> into) { return drainTo(into, Integer.MAX_VALUE); }
  public int drainTo(Collection<? super E> into, int max) { int n = 0; while (n < max && size() > 0) { into.add(poll()); n++; } return n; }
}

class LinkedBlockingDeque<E> extends LinkedBlockingQueue<E> {
  public LinkedBlockingDeque() { super(); }
  public LinkedBlockingDeque(int capacity) { super(capacity); }
}

class LinkedTransferQueue<E> extends LinkedBlockingQueue<E> implements TransferQueue<E> {
  public LinkedTransferQueue() { super(); }
}

class ArrayBlockingQueue<E> extends LinkedBlockingQueue<E> {
  public ArrayBlockingQueue(int capacity) { super(capacity); }
  public ArrayBlockingQueue(int capacity, boolean fair) { super(capacity); }
}

class SynchronousQueue<E> extends LinkedBlockingQueue<E> {
  int takers;
  public SynchronousQueue() { super(); }
  public SynchronousQueue(boolean fair) { super(); }
  public boolean offer(E e) { return takers > size() && super.offer(e); }
  public boolean add(E e) { return super.offer(e); }
  public void put(E e) throws InterruptedException {
    if (e == null) throw new NullPointerException();
    super.offer(e);
    Wait$.interruptibly(() -> !contains(e), 0L);
  }
  public E take() throws InterruptedException { takers++; try { return super.take(); } finally { takers--; } }
  public E poll(long timeout, TimeUnit unit) throws InterruptedException { takers++; try { return super.poll(timeout, unit); } finally { takers--; } }
  public int remainingCapacity() { return 0; }
}

class PriorityBlockingQueue<E> extends PriorityQueue<E> implements BlockingQueue<E> {
  public PriorityBlockingQueue() { super(); }
  public PriorityBlockingQueue(int capacity) { super(); }
  public PriorityBlockingQueue(int capacity, Comparator<? super E> c) { super(c); }
  public PriorityBlockingQueue(Collection<? extends E> c) { super(c); }
  public boolean add(E e) { return offer(e); }
  public boolean offer(E e) { if (e == null) throw new NullPointerException(); super.add(e); Native$.progress(); return true; }
  public boolean offer(E e, long timeout, TimeUnit unit) { return offer(e); }
  public void put(E e) { offer(e); }
  public E poll(long timeout, TimeUnit unit) throws InterruptedException { Wait$.interruptibly(() -> size() > 0, Wait$.deadline(unit.toNanos(timeout))); return poll(); }
  public E take() throws InterruptedException { Wait$.interruptibly(() -> size() > 0, 0L); return poll(); }
  public int remainingCapacity() { return Integer.MAX_VALUE; }
  public int drainTo(Collection<? super E> into) { return drainTo(into, Integer.MAX_VALUE); }
  public int drainTo(Collection<? super E> into, int max) { int n = 0; while (n < max && size() > 0) { into.add(poll()); n++; } return n; }
}

class DelayQueue<E extends Delayed> {
  PriorityQueue<E> heap = new PriorityQueue<>((a, b) -> a.compareTo(b));
  public DelayQueue() { }
  public boolean add(E e) { return offer(e); }
  public void put(E e) { offer(e); }
  public boolean offer(E e) { heap.add(e); Native$.progress(); return true; }
  boolean due$() { return !heap.isEmpty() && heap.peek().getDelay(TimeUnit.NANOSECONDS) <= 0L; }
  public E take() throws InterruptedException { Wait$.interruptibly(() -> due$(), 0L); return heap.poll(); }
  public E poll() { return due$() ? heap.poll() : null; }
  public E poll(long timeout, TimeUnit unit) throws InterruptedException { return Wait$.interruptibly(() -> due$(), Wait$.deadline(unit.toNanos(timeout))) ? heap.poll() : null; }
  public E peek() { return heap.peek(); }
  public int size() { return heap.size(); }
  public boolean isEmpty() { return heap.isEmpty(); }
}

class ThreadLocalRandom extends Random {
  static ThreadLocalRandom only;
  ThreadLocalRandom() { super(); }
  static ThreadLocalRandom current() { if (only == null) only = new ThreadLocalRandom(); return only; }
}

package java.util.concurrent.locks;

interface Lock {
  void lock();
  void lockInterruptibly() throws InterruptedException;
  boolean tryLock();
  boolean tryLock(long time, TimeUnit unit) throws InterruptedException;
  void unlock();
  Condition newCondition();
}

interface Condition {
  void await() throws InterruptedException;
  boolean await(long time, TimeUnit unit) throws InterruptedException;
  long awaitNanos(long nanos) throws InterruptedException;
  void awaitUninterruptibly();
  void signal();
  void signalAll();
}

class ReentrantLock implements Lock {
  Thread owner;
  int holds;
  boolean fair;
  ArrayDeque<Thread> queue = new ArrayDeque<>();
  public ReentrantLock() { }
  public ReentrantLock(boolean fair) { this.fair = fair; }
  boolean free$(Thread me) { return owner == null && (queue.isEmpty() || queue.peek() == me) || owner == me; }
  void take$(Thread me) { owner = me; holds++; }
  public void lock() {
    Thread me = Thread.currentThread();
    if (!free$(me)) {
      queue.add(me);
      me.waiting = 1;
      Wait$.until(() -> free$(me), 0L);
      me.waiting = 0;
      queue.remove(me);
    }
    take$(me);
  }
  public void lockInterruptibly() throws InterruptedException {
    Thread me = Thread.currentThread();
    if (!free$(me) || me.interrupted) {
      queue.add(me);
      try { Wait$.interruptibly(() -> free$(me), 0L); } finally { queue.remove(me); }
    }
    take$(me);
  }
  public boolean tryLock() {
    Thread me = Thread.currentThread();
    if (owner != null && owner != me) { Native$.tick(); return false; }
    take$(me);
    return true;
  }
  public boolean tryLock(long time, TimeUnit unit) throws InterruptedException {
    Thread me = Thread.currentThread();
    if (!free$(me)) {
      queue.add(me);
      try { if (!Wait$.interruptibly(() -> free$(me), Wait$.deadline(unit.toNanos(time)))) return false; } finally { queue.remove(me); }
    }
    take$(me);
    return true;
  }
  public void unlock() {
    if (owner != Thread.currentThread()) throw new IllegalMonitorStateException();
    if (--holds == 0) owner = null;
    Native$.progress();
  }
  public Condition newCondition() { return new LockCondition$(this); }
  public boolean isLocked() { return owner != null; }
  public boolean isHeldByCurrentThread() { return owner == Thread.currentThread(); }
  public int getHoldCount() { return isHeldByCurrentThread() ? holds : 0; }
  public final boolean isFair() { return fair; }
  public final boolean hasQueuedThreads() { return !queue.isEmpty(); }
  public final int getQueueLength() { return queue.size(); }
  public String toString() { return Native$.identityString(this) + (owner == null ? "[Unlocked]" : "[Locked by thread " + owner.getName() + "]"); }
}

class LockCondition$ implements Condition {
  ReentrantLock lock;
  ArrayDeque<Object[]> waiters = new ArrayDeque<>();
  LockCondition$(ReentrantLock lock) { this.lock = lock; }
  boolean await$(long deadline, boolean interruptible) throws InterruptedException {
    Thread me = Thread.currentThread();
    if (lock.owner != me) throw new IllegalMonitorStateException();
    int holds = lock.holds;
    Object[] w = new Object[] { null };
    waiters.add(w);
    lock.holds = 0;
    lock.owner = null;
    Native$.progress();
    try {
      if (interruptible) return Wait$.interruptibly(() -> w[0] != null, deadline);
      return Wait$.until(() -> w[0] != null, deadline);
    } finally {
      waiters.remove(w);
      lock.lock();
      lock.holds = holds;
    }
  }
  public void await() throws InterruptedException { await$(0L, true); }
  public boolean await(long time, TimeUnit unit) throws InterruptedException { return await$(Wait$.deadline(unit.toNanos(time)), true); }
  public long awaitNanos(long nanos) throws InterruptedException { long d = Wait$.deadline(nanos); await$(d, true); return d - System.nanoTime(); }
  public void awaitUninterruptibly() { try { await$(0L, false); } catch (InterruptedException e) { } }
  void check$() { if (lock.owner != Thread.currentThread()) throw new IllegalMonitorStateException(); }
  public void signal() { check$(); Object[] w = waiters.poll(); if (w != null) w[0] = Boolean.TRUE; Native$.progress(); }
  public void signalAll() { check$(); while (!waiters.isEmpty()) waiters.poll()[0] = Boolean.TRUE; Native$.progress(); }
}

interface ReadWriteLock { Lock readLock(); Lock writeLock(); }

class ReentrantReadWriteLock implements ReadWriteLock {
  int readers;
  HashMap<Thread, Integer> held = new HashMap<>();
  ReentrantLock write = new ReentrantLock();
  ReadLock$ read = new ReadLock$(this);
  WriteLock$ writer = new WriteLock$(this);
  public ReentrantReadWriteLock() { }
  public ReentrantReadWriteLock(boolean fair) { }
  public Lock readLock() { return read; }
  public Lock writeLock() { return writer; }
  public int getReadLockCount() { return readers; }
  public boolean isWriteLocked() { return write.isLocked(); }
  public boolean isWriteLockedByCurrentThread() { return write.isHeldByCurrentThread(); }
  public int getReadHoldCount() { return held.getOrDefault(Thread.currentThread(), 0); }
}

class ReadLock$ implements Lock {
  ReentrantReadWriteLock rw;
  ReadLock$(ReentrantReadWriteLock rw) { this.rw = rw; }
  boolean free$() { return rw.write.owner == null || rw.write.owner == Thread.currentThread(); }
  void take$() { rw.readers++; rw.held.merge(Thread.currentThread(), 1, (a, b) -> a + b); }
  public void lock() { Wait$.until(() -> free$(), 0L); take$(); }
  public void lockInterruptibly() throws InterruptedException { Wait$.interruptibly(() -> free$(), 0L); take$(); }
  public boolean tryLock() { if (!free$()) return false; take$(); return true; }
  public boolean tryLock(long time, TimeUnit unit) throws InterruptedException { if (!Wait$.interruptibly(() -> free$(), Wait$.deadline(unit.toNanos(time)))) return false; take$(); return true; }
  public void unlock() {
    Thread me = Thread.currentThread();
    int n = rw.held.getOrDefault(me, 0);
    if (n == 0) throw new IllegalMonitorStateException("attempt to unlock read lock, not locked by current thread");
    if (n == 1) rw.held.remove(me); else rw.held.put(me, n - 1);
    rw.readers--;
    Native$.progress();
  }
  public Condition newCondition() { throw new UnsupportedOperationException(); }
}

class WriteLock$ implements Lock {
  ReentrantReadWriteLock rw;
  WriteLock$(ReentrantReadWriteLock rw) { this.rw = rw; }
  boolean free$() { return rw.readers == 0 && (rw.write.owner == null || rw.write.owner == Thread.currentThread()) || rw.write.owner == Thread.currentThread(); }
  public void lock() { Wait$.until(() -> free$(), 0L); rw.write.take$(Thread.currentThread()); }
  public void lockInterruptibly() throws InterruptedException { Wait$.interruptibly(() -> free$(), 0L); rw.write.take$(Thread.currentThread()); }
  public boolean tryLock() { if (!free$()) return false; rw.write.take$(Thread.currentThread()); return true; }
  public boolean tryLock(long time, TimeUnit unit) throws InterruptedException { if (!Wait$.interruptibly(() -> free$(), Wait$.deadline(unit.toNanos(time)))) return false; rw.write.take$(Thread.currentThread()); return true; }
  public void unlock() { rw.write.unlock(); }
  public Condition newCondition() { return rw.write.newCondition(); }
}

class StampedLock {
  ReentrantReadWriteLock rw = new ReentrantReadWriteLock();
  long stamp = 256L;
  public StampedLock() { }
  public long writeLock() { rw.writeLock().lock(); stamp += 128L; return stamp; }
  public void unlockWrite(long s) { stamp += 128L; rw.writeLock().unlock(); }
  public long readLock() { rw.readLock().lock(); return stamp + 1L; }
  public void unlockRead(long s) { rw.readLock().unlock(); }
  public void unlock(long s) { if (rw.isWriteLocked()) unlockWrite(s); else unlockRead(s); }
  public long tryOptimisticRead() { return rw.isWriteLocked() ? 0L : stamp; }
  public boolean validate(long s) { return s != 0L && s == stamp; }
}

package java.util.concurrent.atomic;

class AtomicReference<V> {
  V value;
  public AtomicReference() { }
  public AtomicReference(V v) { value = v; }
  public final V get() { return value; }
  public final V getPlain() { return value; }
  public final V getAcquire() { return value; }
  public final void set(V v) { value = v; }
  public final void lazySet(V v) { value = v; }
  public final V getAndSet(V v) { V old = value; value = v; return old; }
  public final boolean compareAndSet(V expect, V v) { if (value != expect) return false; value = v; return true; }
  public final boolean weakCompareAndSetPlain(V expect, V v) { return compareAndSet(expect, v); }
  public final V updateAndGet(UnaryOperator<V> f) { value = f.apply(value); return value; }
  public final V getAndUpdate(UnaryOperator<V> f) { V old = value; value = f.apply(old); return old; }
  public final V accumulateAndGet(V x, BinaryOperator<V> f) { value = f.apply(value, x); return value; }
  public final V getAndAccumulate(V x, BinaryOperator<V> f) { V old = value; value = f.apply(old, x); return old; }
  public String toString() { return String.valueOf(value); }
}

class AtomicIntegerArray {
  int[] a;
  public AtomicIntegerArray(int n) { a = new int[n]; }
  public AtomicIntegerArray(int[] src) { a = src.clone(); }
  public final int length() { return a.length; }
  public final int get(int i) { return a[i]; }
  public final void set(int i, int v) { a[i] = v; }
  public final int getAndSet(int i, int v) { int old = a[i]; a[i] = v; return old; }
  public final boolean compareAndSet(int i, int expect, int v) { if (a[i] != expect) return false; a[i] = v; return true; }
  public final int incrementAndGet(int i) { return ++a[i]; }
  public final int decrementAndGet(int i) { return --a[i]; }
  public final int getAndIncrement(int i) { return a[i]++; }
  public final int getAndDecrement(int i) { return a[i]--; }
  public final int addAndGet(int i, int d) { a[i] += d; return a[i]; }
  public final int getAndAdd(int i, int d) { int old = a[i]; a[i] += d; return old; }
  public final int updateAndGet(int i, IntUnaryOperator f) { a[i] = f.applyAsInt(a[i]); return a[i]; }
  public final int accumulateAndGet(int i, int x, IntBinaryOperator f) { a[i] = f.applyAsInt(a[i], x); return a[i]; }
  public String toString() { return Arrays.toString(a); }
}

class AtomicLongArray {
  long[] a;
  public AtomicLongArray(int n) { a = new long[n]; }
  public AtomicLongArray(long[] src) { a = src.clone(); }
  public final int length() { return a.length; }
  public final long get(int i) { return a[i]; }
  public final void set(int i, long v) { a[i] = v; }
  public final boolean compareAndSet(int i, long expect, long v) { if (a[i] != expect) return false; a[i] = v; return true; }
  public final long incrementAndGet(int i) { return ++a[i]; }
  public final long decrementAndGet(int i) { return --a[i]; }
  public final long getAndIncrement(int i) { return a[i]++; }
  public final long addAndGet(int i, long d) { a[i] += d; return a[i]; }
  public final long getAndAdd(int i, long d) { long old = a[i]; a[i] += d; return old; }
  public String toString() { return Arrays.toString(a); }
}

class LongAdder {
  long total;
  public LongAdder() { }
  public void add(long x) { total += x; }
  public void increment() { total++; }
  public void decrement() { total--; }
  public long sum() { return total; }
  public void reset() { total = 0L; }
  public long sumThenReset() { long s = total; total = 0L; return s; }
  public long longValue() { return total; }
  public int intValue() { return (int) total; }
  public double doubleValue() { return (double) total; }
  public String toString() { return Long.toString(total); }
}

class DoubleAdder {
  double total;
  public DoubleAdder() { }
  public void add(double x) { total += x; }
  public double sum() { return total; }
  public void reset() { total = 0.0; }
  public double doubleValue() { return total; }
  public String toString() { return Double.toString(total); }
}

class LongAccumulator {
  LongBinaryOperator f;
  long identity;
  long value;
  public LongAccumulator(LongBinaryOperator f, long identity) { this.f = f; this.identity = identity; value = identity; }
  public void accumulate(long x) { value = f.applyAsLong(value, x); }
  public long get() { return value; }
  public void reset() { value = identity; }
  public long longValue() { return value; }
  public int intValue() { return (int) value; }
  public String toString() { return Long.toString(value); }
}

package java.util;

class TimerTask implements Runnable {
  boolean cancelled;
  long due;
  public TimerTask() { }
  public void run() { }
  public boolean cancel() { boolean was = !cancelled; cancelled = true; return was; }
}

class Timer {
  static int serial = 0;
  boolean cancelled;
  boolean daemon;
  String name;
  int pending;
  public Timer() { this("Timer-" + serial++, false); }
  public Timer(boolean daemon) { this("Timer-" + serial++, daemon); }
  public Timer(String name) { this(name, false); }
  PriorityQueue<Object[]> queue = new PriorityQueue<>((a, b) -> Long.compare((Long) a[0], (Long) b[0]));
  public Timer(String name, boolean daemon) {
    this.name = name;
    this.daemon = daemon;
    Thread t = new Thread(null, () -> loop$(), name);
    t.setDaemon(daemon);
    t.start();
  }
  void loop$() {
    while (!cancelled) {
      Object[] e = queue.peek();
      if (e == null) { Native$.park(); continue; }
      long due = (Long) e[0];
      long left = due - System.nanoTime();
      if (left > 0L) { Native$.sleep(Math.min(left, 1000000L), Thread.currentThread()); continue; }
      queue.poll();
      TimerTask task = (TimerTask) e[1];
      long period = (Long) e[2];
      if (task.cancelled) continue;
      if (period > 0L) queue.add(new Object[] { due + period, task, period });
      task.run();
    }
  }
  void add$(TimerTask t, long delay, long period) {
    if (delay < 0) throw new IllegalArgumentException("Negative delay.");
    if (cancelled) throw new IllegalStateException("Timer already cancelled.");
    queue.add(new Object[] { System.nanoTime() + delay * 1000000L, t, period * 1000000L });
    Native$.progress();
  }
  public void schedule(TimerTask t, long delay) { add$(t, delay, 0L); }
  public void schedule(TimerTask t, long delay, long period) { add$(t, delay, period); }
  public void scheduleAtFixedRate(TimerTask t, long delay, long period) { add$(t, delay, period); }
  public void cancel() { cancelled = true; queue.clear(); Native$.progress(); }
}
