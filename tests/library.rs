//! Programs on the JDK packages javars supplies as Java source (`src/jdklib`):
//! threads and `java.util.concurrent`, `java.time`, files, and the small
//! `java.util`/`java.text`/`java.security` utilities, with the reflection and
//! runtime services beside them.
//!
//! Each `tests/data/library/NAME.java` was run on OpenJDK 27 under
//! `-Duser.language=en -Duser.country=`, and its standard output is frozen in
//! `NAME.expected`, so the suite needs no JDK in CI. The programs are written so that
//! their output does not depend on the schedule, the machine's zone or its files.

use std::process::Command;

/// Run a frozen program and hold its standard output and exit status to the
/// JDK's.
fn check(name: &str, status: i32) {
    let data = concat!(env!("CARGO_MANIFEST_DIR"), "/tests/data/library");
    let want = std::fs::read_to_string(format!("{data}/{name}.expected")).expect("frozen output");
    let out = Command::new(env!("CARGO_BIN_EXE_java"))
        .arg(format!("{data}/{name}.java"))
        .output()
        .expect("spawn java");
    let err = String::from_utf8_lossy(&out.stderr);
    assert_eq!(String::from_utf8_lossy(&out.stdout), want, "stderr: {err}");
    assert_eq!(out.status.code(), Some(status), "stderr: {err}");
}

/// One test per frozen program.
macro_rules! programs {
    ($($(#[$doc:meta])* $name:ident => $status:expr;)*) => {
        $($(#[$doc])* #[test] fn $name() { check(stringify!($name), $status); })*
    };
}

programs! {
    /// `start`/`join`, a `synchronized` counter, names, a `Thread` subclass.
    thread_basics => 0;
    /// `ExecutorService`, `Future`, `CompletableFuture`, `CountDownLatch`.
    executor_basics => 0;
    /// Weakly consistent iteration, null refusal, hash and sorted order.
    concurrent_collections => 0;
    /// `Condition`, bounded queues, barriers, interruption, `ExecutionException`.
    locks_and_queues => 0;
    /// Composition, failure wrapping, `invokeAll`, scheduling, fork/join.
    futures => 0;
    /// `Timer`, `ThreadLocal`, `wait`/`notifyAll`, uncaught-exception handlers.
    timers_and_monitors => 0;
    thread_pool_matrix => 0;
    /// A hook runs after an uncaught exception, whose status 1 stands.
    shutdown_hook => 1;
    time_basics => 0;
    /// Adjusters, zones and their gaps, parsing and its errors, field access.
    time_calendar => 0;
    file_handles => 0;
    /// Readers, writers, `Files.walk`, copy/move/delete refusals, `Path` algebra.
    file_tree => 0;
    csv_repository => 0;
    uuid_and_locale => 0;
    system_properties => 0;
    digests => 0;
    /// `DecimalFormat` patterns, `MessageFormat`, `Properties`, `SimpleDateFormat`.
    number_and_date_text => 0;
    io_exceptions => 0;
    /// Runaway recursion raises a catchable `StackOverflowError`.
    stack_overflow => 0;
    class_objects => 0;
    class_hierarchy => 0;
    /// A user's `Duration`, `File`, `Thread`… win over the library's.
    user_types_named_like_the_jdk => 0;
    exception_causes => 0;
    event_bus_and_cache => 0;
    /// `import module java.base;` makes every package visible.
    module_import => 0;
    /// `System.setOut` into a `ByteArrayOutputStream`, and writers over one.
    output_capture => 0;
    /// Subclassed, buffered, marked, file and `Data` streams, and their errors.
    byte_streams => 0;
    /// Text and data streams over the console beside in-memory ones.
    console_streams => 0;
    binary_files => 0;
    /// `C::m` is the static of `C`, not of whichever class declares an `m`.
    static_method_references => 0;
    /// `sorted()` orders a user's `Comparable`, stably and in n log n.
    stream_natural_order => 0;
    /// A constant's body and a static method name the other constants bare.
    enum_sibling_constants => 0;
    state_machine_and_graph => 0;
    log_report => 0;
    sealed_expressions => 0;
    /// Methods, fields and types outside any class, `void main`, and `IO`.
    compact_source_file => 0;
    instance_main => 0;
    /// Single and on-demand static imports, hidden by the unit's own names.
    static_imports => 0;
}
