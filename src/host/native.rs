//! `Native$`: what the Java sources of [`crate::jdklib`] cannot express.
//!
//! Each entry is a static of a pseudo-class no program can name by accident —
//! the threads ([`super::threads`]), the clock and the time-zone database, the
//! file system, digests, and a few reads of the host's own object model.

use super::{
    array_items, close_sink, heap_alloc, io_method, open_sink, system_static, threads, write_sink,
    ByteSink, Fault, HostObj, JavaNumeric, FILES, HEAP,
};
use fusevm::{Value, VM};
use std::cell::RefCell;
use std::io::{ErrorKind, Read, Write};
use std::path::{Path, PathBuf};
use std::time::{SystemTime, UNIX_EPOCH};

/// The call depth at which a program that names `StackOverflowError` gets one:
/// about what the JDK default stack holds of small frames.
const MAX_FRAMES: usize = 12_000;

/// Run `Native$.method(args)`.
pub(super) fn call(vm: &mut VM, method: &str, args: &[Value]) -> Result<Value, Fault> {
    let done = Ok(Value::Undef);
    match (method, args) {
        ("spawn", [thread, run, daemon]) => {
            threads::spawn(vm, thread.clone(), run.clone(), daemon.is_truthy());
            done
        }
        ("current", []) => Ok(threads::current()),
        ("setCurrent", [t]) => {
            threads::set_current(t.clone());
            done
        }
        // A method entry, in a program that names `StackOverflowError`.
        ("frame", []) if vm.frames.len() > MAX_FRAMES => {
            Err(Fault::java("StackOverflowError", String::new()))
        }
        ("frame", []) => done,
        ("hook", [thread, body]) => {
            let fresh = threads::hook(thread.clone(), body.clone());
            Ok(Value::bool(fresh))
        }
        ("unhook", [thread]) => Ok(Value::bool(threads::unhook(thread))),
        ("park", []) => {
            threads::park(vm);
            done
        }
        ("tick", []) => {
            threads::tick(vm);
            done
        }
        // `method`, called with `locale` first, as the root locale runs it.
        ("rootLocale", [locale, method]) => match text(locale).split('_').next() {
            Some("" | "en") => done,
            Some(other) if !matches!(other, "tr" | "az" | "lt") && text(method) != "format" => done,
            _ => Err(Fault::internal(format!(
                "javars: `{}` in locale `{}`: javars formats in the root locale",
                text(method),
                text(locale)
            ))),
        },
        ("progress", []) => {
            threads::progress();
            done
        }
        // Sleeps until the time is up or `thread`'s `interrupted` field is set.
        ("sleep", [nanos, thread]) => {
            let wakes = || flag_field(thread, "interrupted");
            threads::sleep(vm, nanos.jint(), &wakes);
            done
        }
        ("monitorEnter", [on]) => threads::monitor_enter(vm, on).map(|()| Value::Undef),
        ("monitorExit", [on]) => {
            threads::monitor_exit(on);
            done
        }
        ("monitorRelease", [on]) => Ok(Value::Int(i64::from(threads::monitor_release(on)))),
        ("monitorRetake", [on, depth]) => {
            threads::monitor_retake(vm, on, depth.jint() as u32);
            done
        }
        ("holdsLock", [on]) => Ok(Value::bool(threads::holds(on))),
        ("identity", [v]) => Ok(Value::Int(identity(v))),
        // `Object.toString()` whatever the class overrides.
        ("identityString", [v]) => Ok(Value::str(format!(
            "{}@{:x}",
            super::qualified_or_binary(&super::instance_class(v).unwrap_or_default()),
            identity(v)
        ))),
        ("epochSecond", []) => Ok(Value::Int(now().0)),
        ("epochNano", []) => Ok(Value::Int(now().1)),
        ("zoneName", []) => Ok(Value::str(local_zone())),
        ("zoneOffset", [zone, at]) => {
            Ok(zone_at(&text(zone), at.jint())
                .map_or(Value::Undef, |(offset, _)| Value::Int(offset)))
        }
        ("zoneAbbreviation", [zone, at]) => {
            Ok(zone_at(&text(zone), at.jint()).map_or(Value::Undef, |(_, name)| Value::str(name)))
        }
        ("randomBytes", [n]) => random_bytes(n.jint().max(0) as usize),
        ("digest", [alg, data]) => Ok(digest(&text(alg), &bytes_of(data))),
        ("cpus", []) => Ok(Value::Int(
            std::thread::available_parallelism().map_or(1, |n| n.get() as i64),
        )),
        ("memory", [which]) => Ok(Value::Int(memory(&text(which)))),
        ("pid", []) => Ok(Value::Int(i64::from(std::process::id()))),
        _ if method.starts_with("stream$") => stream(vm, &method["stream$".len()..], args),
        _ => match (method.strip_prefix("file$"), args) {
            (Some(op), [path, rest @ ..]) => file(op, &text(path), rest),
            _ => Err(Fault::internal(format!(
                "javars: unknown native `{method}` with {} argument(s)",
                args.len()
            ))),
        },
    }
}

/// `System.identityHashCode`: the number the default `toString()` prints after
/// its `@`, and 0 for `null`. A string lives outside the heap and answers from
/// its address.
pub(super) fn identity(v: &Value) -> i64 {
    match v {
        Value::Obj(id) => i64::from(*id),
        Value::Str(s) => (std::sync::Arc::as_ptr(s) as usize >> 4 & 0x7fff_ffff) as i64,
        Value::Undef => 0,
        other => other.jint() & 0x7fff_ffff,
    }
}

fn text(v: &Value) -> String {
    v.as_str_cow().into_owned()
}

fn bytes_of(v: &Value) -> Vec<u8> {
    array_items(v)
        .unwrap_or_default()
        .iter()
        .map(|b| b.jint() as u8)
        .collect()
}

/// A Java `byte[]` holding `bytes`.
fn byte_array(bytes: &[u8]) -> Value {
    let items = bytes.iter().map(|b| Value::Int(i64::from(*b as i8)));
    Value::Obj(heap_alloc(HostObj::Array(items.collect())))
}

fn flag_field(object: &Value, name: &str) -> bool {
    let Value::Obj(id) = object else {
        return false;
    };
    HEAP.with(|h| match h.borrow().get(*id as usize) {
        Some(HostObj::Instance { fields, .. }) => fields.get(name).is_some_and(|v| v.is_truthy()),
        _ => false,
    })
}

/// The wall clock, as seconds since the epoch and nanoseconds of the second.
fn now() -> (i64, i64) {
    let d = SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .unwrap_or_default();
    // The JDK's clock ticks in microseconds on the platforms javars runs on.
    (d.as_secs() as i64, i64::from(d.subsec_micros()) * 1000)
}

const ZONEINFO: &str = "/usr/share/zoneinfo";

/// The system's time zone, as the JDK finds it: `TZ`, or the zone file
/// `/etc/localtime` links to.
fn local_zone() -> String {
    if let Some(tz) = std::env::var("TZ").ok().filter(|t| !t.is_empty()) {
        return tz.trim_start_matches(':').to_string();
    }
    let link = std::fs::read_link("/etc/localtime").unwrap_or_default();
    let link = link.to_string_lossy();
    match link.split_once("zoneinfo/") {
        Some((_, name)) => name.to_string(),
        None => "Z".to_string(),
    }
}

/// The offset from UTC, in seconds, zone `zone` observes at `at` and its
/// abbreviation there, or `None` when the zone database has no such zone.
fn zone_at(zone: &str, at: i64) -> Option<(i64, String)> {
    let named = !zone.is_empty()
        && !zone.starts_with('/')
        && !zone.split('/').any(|p| p == ".." || p.is_empty());
    let data = named
        .then(|| std::fs::read(Path::new(ZONEINFO).join(zone)).ok())
        .flatten()?;
    tzif_at(&data, at)
}

/// Read an offset out of a TZif file (RFC 8536): the last transition at or
/// before `at` in the 64-bit block, or the footer's rule past the last one.
fn tzif_at(data: &[u8], at: i64) -> Option<(i64, String)> {
    let be32 = |at: usize| Some(i32::from_be_bytes(data.get(at..at + 4)?.try_into().ok()?));
    let counts = |base: usize| -> Option<[usize; 6]> {
        let mut out = [0; 6];
        for (i, c) in out.iter_mut().enumerate() {
            *c = be32(base + 20 + 4 * i)? as usize;
        }
        Some(out)
    };
    if data.get(..4)? != b"TZif" {
        return None;
    }
    let [utc, std, leap, times, types, chars] = counts(0)?;
    let v1 = 44 + times * 5 + types * 6 + chars + leap * 8 + std + utc;
    let [utc, std, leap, times, types, chars] = counts(v1)?;
    let trans = v1 + 44;
    let index = trans + times * 8;
    let infos = index + times;
    let transition = |i: usize| {
        Some(i64::from_be_bytes(
            data.get(trans + i * 8..trans + i * 8 + 8)?
                .try_into()
                .ok()?,
        ))
    };
    let offset = |ty: usize| {
        let info = infos + ty * 6;
        let name = data.get(infos + types * 6 + usize::from(*data.get(info + 5)?)..)?;
        let name = name.split(|b| *b == 0).next()?;
        Some((
            i64::from(be32(info)?),
            String::from_utf8_lossy(name).into_owned(),
        ))
    };
    let mut last = None;
    for i in 0..times {
        if transition(i)? > at {
            break;
        }
        last = Some(i);
    }
    match last {
        Some(i) if i + 1 < times => offset(usize::from(*data.get(index + i)?)),
        None if times > 0 => offset(0),
        _ => {
            let footer = infos + types * 6 + chars + leap * 12 + std + utc + 1;
            let rule = std::str::from_utf8(data.get(footer..)?).ok()?;
            posix_at(rule.trim_end(), at).or_else(|| match last {
                Some(i) => offset(usize::from(*data.get(index + i)?)),
                None => offset(0),
            })
        }
    }
}

/// The offset and name a POSIX `TZ` rule (`EST5EDT,M3.2.0,M11.1.0`) gives at
/// `at`.
fn posix_at(rule: &str, at: i64) -> Option<(i64, String)> {
    /// A zone abbreviation and what follows it.
    fn name(s: &str) -> (&str, &str) {
        match s.strip_prefix('<') {
            Some(rest) => rest.split_once('>').unwrap_or((rest, "")),
            None => {
                let rest = s.trim_start_matches(|c: char| c.is_ascii_alphabetic());
                (&s[..s.len() - rest.len()], rest)
            }
        }
    }
    /// `[+-]hh[:mm[:ss]]` in seconds, and what follows it.
    fn hms(s: &str) -> Option<(i64, &str)> {
        let end = s
            .find(|c: char| !(c.is_ascii_digit() || matches!(c, '+' | '-' | ':')))
            .unwrap_or(s.len());
        let (t, rest) = s.split_at(end);
        let neg = t.starts_with('-');
        let mut secs = 0;
        for (i, p) in t.trim_start_matches(['+', '-']).split(':').enumerate() {
            secs += p.parse::<i64>().ok()? * [3600, 60, 1].get(i)?;
        }
        Some((if neg { -secs } else { secs }, rest))
    }
    /// The second of the year `year` at which an `Mm.w.d[/time]` rule falls.
    fn when(r: &str, year: i64) -> Option<i64> {
        let (day, time) = r.split_once('/').unwrap_or((r, "2"));
        let mut p = day.strip_prefix('M')?.split('.').map(str::parse::<i64>);
        let (m, w, d) = (p.next()?.ok()?, p.next()?.ok()?, p.next()?.ok()?);
        let first = days_from_civil(year, m, 1);
        let weekday = (first + 4).rem_euclid(7);
        let mut date = first + (d - weekday).rem_euclid(7) + (w - 1) * 7;
        let next = match m {
            12 => days_from_civil(year + 1, 1, 1),
            _ => days_from_civil(year, m + 1, 1),
        };
        if date >= next {
            date -= 7;
        }
        Some(date * 86400 + hms(time)?.0)
    }
    let (std_name, rest) = name(rule);
    let (std, rest) = hms(rest)?;
    let std = -std;
    if rest.is_empty() {
        return Some((std, std_name.to_string()));
    }
    let (dst_name, after) = name(rest);
    let (dst, rules) = match after.strip_prefix(',') {
        Some(r) => (std + 3600, r),
        None => {
            let (d, r) = hms(after)?;
            (-d, r.strip_prefix(',')?)
        }
    };
    let (start, end) = rules.split_once(',')?;
    let year = civil_year((at + std).div_euclid(86400));
    let (on, off) = (when(start, year)? - std, when(end, year)? - dst);
    let summer = match on < off {
        true => (on..off).contains(&at),
        false => !(off..on).contains(&at),
    };
    Some(if summer {
        (dst, dst_name.to_string())
    } else {
        (std, std_name.to_string())
    })
}

/// Days since the epoch of a proleptic Gregorian date.
fn days_from_civil(y: i64, m: i64, d: i64) -> i64 {
    let y = if m <= 2 { y - 1 } else { y };
    let era = y.div_euclid(400);
    let yoe = y - era * 400;
    let doy = (153 * ((m + 9) % 12) + 2) / 5 + d - 1;
    era * 146_097 + yoe * 365 + yoe / 4 - yoe / 100 + doy - 719_468
}

fn civil_year(days: i64) -> i64 {
    let mut y = 1970 + days.div_euclid(366);
    while days_from_civil(y + 1, 1, 1) <= days {
        y += 1;
    }
    y
}

fn random_bytes(n: usize) -> Result<Value, Fault> {
    let mut buf = vec![0; n];
    std::fs::File::open("/dev/urandom")
        .and_then(|mut f| f.read_exact(&mut buf))
        .map_err(|e| Fault::internal(format!("javars: /dev/urandom: {e}")))?;
    Ok(byte_array(&buf))
}

/// `MessageDigest`'s algorithms; `null` for a name it has no provider for.
fn digest(algorithm: &str, data: &[u8]) -> Value {
    use sha2::Digest;
    let out = match algorithm.to_ascii_uppercase().as_str() {
        "MD5" => md5::Md5::digest(data).to_vec(),
        "SHA" | "SHA1" | "SHA-1" => sha1::Sha1::digest(data).to_vec(),
        "SHA-224" => sha2::Sha224::digest(data).to_vec(),
        "SHA-256" => sha2::Sha256::digest(data).to_vec(),
        "SHA-384" => sha2::Sha384::digest(data).to_vec(),
        "SHA-512" => sha2::Sha512::digest(data).to_vec(),
        _ => return Value::Undef,
    };
    byte_array(&out)
}

/// `Runtime`'s memory figures: the machine's memory, and this process's peak
/// use of it.
fn memory(which: &str) -> i64 {
    // SAFETY: `getrusage` fills the struct it is given, and `sysconf` reads
    // two constants of the system.
    unsafe {
        match which {
            "used" => {
                let mut u: libc::rusage = std::mem::zeroed();
                libc::getrusage(libc::RUSAGE_SELF, &mut u);
                let unit = if cfg!(target_os = "macos") { 1 } else { 1024 };
                u.ru_maxrss * unit
            }
            _ => libc::sysconf(libc::_SC_PHYS_PAGES) * libc::sysconf(libc::_SC_PAGESIZE),
        }
    }
}

/// The `java.nio.file` exception an I/O failure on `path` raises, with the
/// message `FileSystemException.getMessage()` builds: the path, and the
/// system's reason where the class does not already say it.
fn io_fault(e: &std::io::Error, path: &str) -> Fault {
    match e.kind() {
        ErrorKind::NotFound => Fault::java("NoSuchFileException", path),
        ErrorKind::AlreadyExists => Fault::java("FileAlreadyExistsException", path),
        ErrorKind::PermissionDenied => Fault::java("AccessDeniedException", path),
        ErrorKind::InvalidData => Fault::java("MalformedInputException", "Input length = 1"),
        _ if e.raw_os_error() == Some(libc::ENOTEMPTY) => {
            Fault::java("DirectoryNotEmptyException", path)
        }
        _ if e.raw_os_error() == Some(libc::EISDIR) => Fault::java("IOException", "Is a directory"),
        _ => {
            let reason = e.to_string();
            let reason = reason.split(" (os error").next().unwrap_or_default();
            Fault::java("FileSystemException", format!("{path}: {reason}"))
        }
    }
}

/// The operations on the file named by `path`.
/// `Native$.stream$op(…)`: the sinks and console under the byte streams of
/// `src/jdklib/streams.java`. A sink is named by its index.
fn stream(vm: &mut VM, op: &str, args: &[Value]) -> Result<Value, Fault> {
    use crate::jio::{Kind, Reader, Sink, WKind, Writer};
    let sink = args.first().map_or(0, |s| s.jint() as u32);
    let console = |vm: &mut VM| system_static(vm, "System", "#in", &[]).unwrap_or(Ok(Value::Undef));
    let writer = |kind, autoflush| {
        let w = Writer::new(kind, Sink::File(sink), autoflush);
        Ok(Value::Obj(heap_alloc(HostObj::Writer(w))))
    };
    let array = |f: &mut dyn FnMut(&mut Vec<u8>)| {
        FILES.with(|t| {
            if let Some(ByteSink::Array(a)) = t.borrow_mut().get_mut(sink as usize) {
                f(a);
            }
        })
    };
    match (op, args) {
        ("array", []) => Ok(Value::Int(i64::from(open_sink(
            ByteSink::Array(Vec::new()),
        )))),
        ("write", [_, data, off, len]) => {
            let (off, len) = (off.jint() as usize, len.jint() as usize);
            write_sink(sink, &bytes_of(data)[off..off + len]).map(|()| Value::Undef)
        }
        ("bytes", [_]) => {
            let mut out = Vec::new();
            array(&mut |a| out.clone_from(a));
            Ok(byte_array(&out))
        }
        ("size", [_]) => {
            let mut n = 0;
            array(&mut |a| n = a.len());
            Ok(Value::Int(n as i64))
        }
        ("reset", [_]) => {
            array(&mut |a| a.clear());
            Ok(Value::Undef)
        }
        ("close", [_]) => {
            close_sink(sink);
            Ok(Value::Undef)
        }
        ("print", [_, autoflush]) => writer(WKind::PrintStream, autoflush.is_truthy()),
        ("writer", [_]) => writer(WKind::OutputStreamWriter, false),
        ("console", []) => console(vm),
        ("stdin", []) => {
            let input = console(vm)?;
            io_method(&input, "read", &[]).unwrap_or(Ok(Value::Int(-1)))
        }
        // A `Reader` decodes leniently, as over a file.
        ("reader", [data]) => {
            let s = String::from_utf8_lossy(&bytes_of(data)).into_owned();
            let r = Reader::text(Kind::InputStreamReader, &text(&readable(s)?));
            Ok(Value::Obj(heap_alloc(HostObj::Reader(r))))
        }
        _ => Err(Fault::internal(format!(
            "javars: unknown stream operation `{op}`"
        ))),
    }
}

/// The `System` properties that describe the machine and the user running the
/// program; `None` for every other key.
pub(super) fn machine_property(key: &str) -> Option<String> {
    let var = |name: &str| std::env::var(name).ok();
    match key {
        "user.dir" => Some(std::env::current_dir().ok()?.to_string_lossy().into_owned()),
        "user.home" => var("HOME"),
        "user.name" => var("USER").or_else(|| var("LOGNAME")),
        "java.io.tmpdir" => Some(std::env::temp_dir().to_string_lossy().into_owned()),
        "file.encoding" | "native.encoding" => Some("UTF-8".to_string()),
        "os.name" => Some(
            match std::env::consts::OS {
                "macos" => "Mac OS X",
                "linux" => "Linux",
                other => other,
            }
            .to_string(),
        ),
        "os.arch" => Some(
            match std::env::consts::ARCH {
                "x86_64" => "amd64",
                other => other,
            }
            .to_string(),
        ),
        _ => None,
    }
}

thread_local! {
    /// The paths `File.deleteOnExit` named, removed by [`delete_at_exit`].
    static AT_EXIT: RefCell<Vec<PathBuf>> = const { RefCell::new(Vec::new()) };
}

/// Remove what `File.deleteOnExit` named, last named first.
pub fn delete_at_exit() {
    for p in AT_EXIT
        .with(|a| std::mem::take(&mut *a.borrow_mut()))
        .iter()
        .rev()
    {
        let _ = match p.is_dir() && !p.is_symlink() {
            true => std::fs::remove_dir(p),
            false => std::fs::remove_file(p),
        };
    }
}

fn file(op: &str, path: &str, args: &[Value]) -> Result<Value, Fault> {
    let p = Path::new(path);
    let fail = |e: std::io::Error| io_fault(&e, path);
    let done = |()| Value::Undef;
    match (op, args) {
        ("text", []) => {
            let bytes = std::fs::read(p).map_err(fail)?;
            let s = String::from_utf8(bytes)
                .map_err(|_| Fault::java("MalformedInputException", "Input length = 1"))?;
            readable(s)
        }
        // A `Reader` decodes leniently, a malformed byte being U+FFFD.
        ("reader", []) => {
            let bytes = std::fs::read(p).map_err(fail)?;
            let s = text(&readable(String::from_utf8_lossy(&bytes).into_owned())?);
            let r = crate::jio::Reader::text(crate::jio::Kind::InputStreamReader, &s);
            Ok(Value::Obj(heap_alloc(HostObj::Reader(r))))
        }
        ("writer", [append]) => {
            use crate::jio::{Sink, WKind, Writer};
            let f = open_for_write(p, append.is_truthy()).map_err(fail)?;
            let sink = Sink::File(open_sink(ByteSink::File(f)));
            let w = Writer::new(WKind::OutputStreamWriter, sink, false);
            Ok(Value::Obj(heap_alloc(HostObj::Writer(w))))
        }
        ("open", [append]) => open_for_write(p, append.is_truthy())
            .map(|f| Value::Int(i64::from(open_sink(ByteSink::File(f)))))
            .map_err(fail),
        ("bytes", []) => std::fs::read(p).map(|b| byte_array(&b)).map_err(fail),
        ("write", [data, append]) => {
            let bytes = match data {
                Value::Str(s) => crate::jstr::encoded(s).into_owned().into_bytes(),
                other => bytes_of(other),
            };
            open_for_write(p, append.is_truthy())
                .and_then(|mut f| f.write_all(&bytes))
                .map(done)
                .map_err(fail)
        }
        ("create", []) => std::fs::OpenOptions::new()
            .write(true)
            .create_new(true)
            .open(p)
            .map(|_| Value::Undef)
            .map_err(fail),
        ("exists", []) => Ok(Value::bool(p.exists())),
        ("isDirectory", []) => Ok(Value::bool(p.is_dir())),
        ("isFile", []) => Ok(Value::bool(p.is_file())),
        ("isLink", []) => Ok(Value::bool(p.is_symlink())),
        ("access", [mode]) => {
            let c = std::ffi::CString::new(path).unwrap_or_default();
            // SAFETY: `c` is a NUL-terminated path that outlives the call.
            let ok = unsafe { libc::access(c.as_ptr(), mode.jint() as libc::c_int) == 0 };
            Ok(Value::bool(ok))
        }
        ("size", []) => std::fs::metadata(p)
            .map(|m| Value::Int(m.len() as i64))
            .map_err(fail),
        ("modified", []) => {
            let t = std::fs::metadata(p)
                .and_then(|m| m.modified())
                .map_err(fail)?;
            let d = t.duration_since(UNIX_EPOCH).unwrap_or_default();
            Ok(Value::Int(d.as_millis() as i64))
        }
        ("list", []) => {
            let mut names = Vec::new();
            for e in std::fs::read_dir(p).map_err(fail)? {
                let name = e.map_err(fail)?.file_name();
                names.push(Value::str(name.to_string_lossy().into_owned()));
            }
            Ok(Value::Obj(heap_alloc(HostObj::Array(names))))
        }
        ("deleteAtExit", []) => {
            AT_EXIT.with(|a| a.borrow_mut().push(p.to_path_buf()));
            Ok(Value::Undef)
        }
        ("mkdir", []) => std::fs::create_dir(p).map(done).map_err(fail),
        ("mkdirs", []) => std::fs::create_dir_all(p).map(done).map_err(fail),
        ("delete", []) => match p.is_dir() && !p.is_symlink() {
            true => std::fs::remove_dir(p),
            false => std::fs::remove_file(p),
        }
        .map(done)
        .map_err(fail),
        ("move", [to]) => std::fs::rename(p, text(to)).map(done).map_err(fail),
        ("copy", [to]) => std::fs::copy(p, text(to))
            .map(|_| Value::Undef)
            .map_err(fail),
        ("real", []) => std::fs::canonicalize(p)
            .map(|r| Value::str(r.to_string_lossy().into_owned()))
            .map_err(fail),
        ("cwd", []) => {
            let d = std::env::current_dir().unwrap_or_else(|_| PathBuf::from("/"));
            Ok(Value::str(d.to_string_lossy().into_owned()))
        }
        ("tmp", []) => Ok(Value::str(
            std::env::temp_dir().to_string_lossy().into_owned(),
        )),
        _ => Err(Fault::internal(format!(
            "javars: unknown file operation `{op}`"
        ))),
    }
}

fn open_for_write(p: &Path, append: bool) -> std::io::Result<std::fs::File> {
    std::fs::OpenOptions::new()
        .create(true)
        .write(true)
        .append(append)
        .truncate(!append)
        .open(p)
}

/// `s` as a Java string, refused when it holds a character javars reserves for
/// an unpaired surrogate (`src/jstr.rs`), as a line of `System.in` is.
fn readable(s: String) -> Result<Value, Fault> {
    match s.chars().find(|c| crate::jstr::is_reserved(*c as u32)) {
        Some(c) => Err(Fault::internal(crate::jstr::reserved_message(c as u32))),
        None => Ok(Value::str(s)),
    }
}
