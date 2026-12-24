//! The parts of the JDK javars supplies as Java source.
//!
//! [`crate::prelude`] established the technique for exceptions and functional
//! interfaces: a class the program names but nobody declared is *written in
//! Java* and parsed by the ordinary parser, so constructors, dispatch,
//! `instanceof`, lambdas and `toString()` all work through the paths user
//! classes take. This module scales that to whole packages — threads and
//! `java.util.concurrent`, `java.time`, `java.nio.file` and `java.io` files,
//! and the small `java.util`/`java.text`/`java.security` utilities. What Java
//! source cannot express (switching threads, reading a file, the clock) is a
//! static of the pseudo-class `Native$`, answered by `src/host/native.rs`.
//!
//! The `.java` files hold several packages each: a `package …;` line at the
//! left margin applies to the declarations below it, and every top-level
//! declaration starts and ends at the left margin. A declaration reaches a
//! program only when the program names it, or something already reached does
//! ([`closure`]), so a program that uses none of them is unchanged.
//!
//! javars flattens nested types into one namespace, so a helper type here
//! carries a `$` in its name: a user's `Node`, `State` or `Task` can never
//! collide with one. A user class that shares its name with a *public* type
//! here wins, exactly as it does in the prelude.

use crate::ast::Program;
use crate::lexer::Tok;
use std::collections::HashSet;
use std::sync::OnceLock;

/// The library's source files.
const FILES: &[&str] = &[
    include_str!("exceptions.java"),
    include_str!("concurrent.java"),
    include_str!("time.java"),
    include_str!("files.java"),
    include_str!("streams.java"),
    include_str!("util.java"),
    include_str!("text.java"),
];

/// Helper types that stand for a *nested* JDK type, by the binary name
/// `getClass().getName()` prints. They cannot be declared nested here: the
/// simple name (`State`) would be taken from the user's own namespace.
const NESTED: &[(&str, &str)] = &[
    ("ThreadState$", "java.lang.Thread$State"),
    ("Parsed$", "java.time.format.Parsed"),
];

/// The nested JDK types a program spells `Outer.Inner`, by the declaration
/// here that stands for each.
const QUALIFIED: &[(&str, &str, &str)] = &[("Thread", "State", "ThreadState$")];

/// Host types whose constructors open a file (`new FileReader(name)`), which
/// the compiler sends through `IO$`: naming one needs that declaration.
const OPENERS: &[&str] = &["FileReader", "FileWriter", "PrintWriter", "PrintStream"];

/// The byte-stream classes the host also models, over the console alone. A
/// program that names only these keeps the host's; one that names any other
/// stream of `streams.java`, or extends one of these, gets the library's.
const CONSOLE_STREAMS: &[&str] = &[
    "InputStream",
    "OutputStream",
    "BufferedInputStream",
    "BufferedOutputStream",
    "FilterInputStream",
    "FilterOutputStream",
];

/// The names that call for the library's byte streams.
const BYTE_STREAMS: &[&str] = &[
    "ByteArrayInputStream",
    "ByteArrayOutputStream",
    "FileInputStream",
    "FileOutputStream",
    "DataInputStream",
    "DataOutputStream",
    "Streams$",
];

/// One top-level declaration of the library.
struct Decl {
    package: &'static str,
    name: &'static str,
    is_interface: bool,
    src: &'static str,
}

/// The `(is interface, name)` a line at the left margin declares, if it opens
/// a type.
fn declared_type(line: &'static str) -> Option<(bool, &'static str)> {
    let mut words = line.split_whitespace();
    let kind = words
        .by_ref()
        .find(|w| !matches!(*w, "public" | "final" | "abstract"))?;
    if !matches!(kind, "class" | "interface" | "enum" | "record") {
        return None;
    }
    let name = words.next()?;
    let end = name.find(['<', '(', '{']).unwrap_or(name.len());
    Some((kind == "interface", &name[..end]))
}

/// Every declaration of the library, split out of [`FILES`] once.
fn decls() -> &'static [Decl] {
    static DECLS: OnceLock<Vec<Decl>> = OnceLock::new();
    DECLS.get_or_init(|| {
        let mut out: Vec<Decl> = Vec::new();
        for file in FILES {
            let mut package = "";
            let mut open: Option<(usize, bool, &'static str)> = None;
            let mut at = 0;
            for line in file.split_inclusive('\n') {
                let start = at;
                at += line.len();
                if let Some(p) = line.strip_prefix("package ") {
                    package = p.trim().trim_end_matches(';');
                } else if open.is_none() && !line.starts_with([' ', '/', '\n']) {
                    open = declared_type(line).map(|(i, n)| (start, i, n));
                }
                // A declaration ends at a brace in the margin, or on its own
                // line when it is written on one.
                let closes = line.starts_with('}')
                    || (open.is_some_and(|o| o.0 == start) && line.trim_end().ends_with('}'));
                if closes {
                    if let Some((from, is_interface, name)) = open.take() {
                        out.push(Decl {
                            package,
                            name,
                            is_interface,
                            src: &file[from..at],
                        });
                    }
                }
            }
        }
        out
    })
}

/// The library types one parsed unit needs, computed from its tokens.
#[derive(Debug, Clone, Default, PartialEq)]
pub struct Needed(Vec<usize>);

impl Needed {
    /// Whether the declaration of `name` is among them.
    pub fn has(&self, name: &str) -> bool {
        self.0.iter().any(|&i| decls()[i].name == name)
    }

    /// The names of the needed types that are classes, not interfaces.
    pub fn class_names(&self) -> impl Iterator<Item = &'static str> + '_ {
        self.0
            .iter()
            .map(|&i| &decls()[i])
            .filter(|d| !d.is_interface)
            .map(|d| d.name)
    }
}

/// Which packages and types a unit imports or spells in full, so that a simple
/// name reaches a library type only where `javac` would resolve it.
pub struct Imports {
    /// Every dotted name in the unit.
    paths: HashSet<String>,
    /// The packages (or types) imported whole, `import java.util.*;`.
    whole: HashSet<String>,
    /// `import module java.base;`, which exports every package here.
    module: bool,
    /// Whether the unit needs the library's byte streams (see
    /// [`CONSOLE_STREAMS`]).
    byte_streams: bool,
}

impl Imports {
    pub fn of(toks: &[crate::lexer::Token]) -> Self {
        let mut out = Self {
            paths: HashSet::new(),
            whole: HashSet::new(),
            module: false,
            byte_streams: false,
        };
        out.byte_streams = toks.windows(2).any(|w| match (&w[0].kind, &w[1].kind) {
            (Tok::Ident(kw), Tok::Ident(n)) if kw == "extends" => {
                CONSOLE_STREAMS.contains(&n.as_str())
            }
            (Tok::Ident(n), _) => BYTE_STREAMS.contains(&n.as_str()),
            _ => false,
        });
        let mut path = String::new();
        for w in toks.windows(2) {
            match (&w[0].kind, &w[1].kind) {
                (Tok::Ident(n), Tok::Dot) => {
                    path.push_str(n);
                    path.push('.');
                }
                (Tok::Dot, Tok::Star) => {
                    out.whole.insert(path.trim_end_matches('.').to_string());
                    path.clear();
                }
                (Tok::Dot, Tok::Ident(_)) => {}
                (Tok::Ident(n), _) => {
                    out.module |= n == "base" && path == "java.";
                    if !path.is_empty() {
                        path.push_str(n);
                        out.paths.insert(std::mem::take(&mut path));
                    }
                }
                _ => path.clear(),
            }
        }
        out
    }

    fn see(&self, d: &Decl) -> bool {
        if CONSOLE_STREAMS.contains(&d.name) && !self.byte_streams {
            return false;
        }
        // `Name$` is reached by the parser's own rewrites, not by the user.
        if d.package == "java.lang" || d.name.ends_with('$') || self.module {
            return true;
        }
        let full = format!("{}.{}", d.package, d.name);
        self.whole.contains(d.package)
            || self.whole.contains(&full)
            || self.paths.iter().any(|p| {
                p.strip_prefix(&full)
                    .is_some_and(|rest| rest.is_empty() || rest.starts_with('.'))
            })
    }
}

/// The library declarations reachable from `idents`: those it names and
/// `imports` lets it see, and those the ones reached name in turn. `declared`
/// are the types the unit declares itself, which are never looked up here.
pub fn closure<'a>(
    idents: impl Iterator<Item = &'a str>,
    imports: &Imports,
    declared: &HashSet<String>,
) -> Needed {
    let find = |n: &str| decls().iter().position(|d| d.name == n);
    let mut work: Vec<usize> = Vec::new();
    let mut seen: HashSet<usize> = HashSet::new();
    if imports.byte_streams {
        work.extend(
            ["Streams$", "StdIn$", "StdOut$"]
                .iter()
                .filter_map(|n| find(n)),
        );
    }
    for n in idents {
        if !declared.contains(n) {
            work.extend(find(n).filter(|&i| imports.see(&decls()[i])));
            if OPENERS.contains(&n) {
                work.extend(find("IO$"));
            }
        }
    }
    while let Some(i) = work.pop() {
        if !seen.insert(i) {
            continue;
        }
        for t in crate::lexer::lex(decls()[i].src).unwrap_or_default() {
            if let Tok::Ident(n) = &t.kind {
                if !declared.contains(n) && !(n == "Duration" && takes_durations(i)) {
                    work.extend(find(n));
                }
            }
        }
    }
    // Declaration order, so the unit reads the same however it was reached.
    let mut out: Vec<usize> = seen.into_iter().collect();
    out.sort_unstable();
    Needed(out)
}

/// Whether declaration `i` names `Duration` only as the parameter of an
/// overload (`Thread.sleep(Duration)`). Such a declaration does not bring
/// `java.time` in: a program that calls the overload names the type itself.
fn takes_durations(i: usize) -> bool {
    !decls()[i].package.starts_with("java.time")
}

/// The declaration standing for the nested type `outer.inner`.
pub fn qualified(outer: &str, inner: &str) -> Option<&'static str> {
    QUALIFIED
        .iter()
        .find(|(o, i, _)| *o == outer && *i == inner)
        .map(|(_, _, d)| *d)
}

/// The JDK's binary name of a library type whose own binary name, as parsed,
/// is `binary` (`LocalDate`, `AbstractMap$Entry`).
fn jdk_binary(binary: &str, needed: &Needed) -> String {
    if let Some((_, full)) = NESTED.iter().find(|(n, _)| *n == binary) {
        return full.to_string();
    }
    needed
        .0
        .iter()
        .map(|&i| &decls()[i])
        .find(|d| {
            binary
                .strip_prefix(d.name)
                .is_some_and(|rest| rest.is_empty() || rest.starts_with('$'))
        })
        .map_or_else(|| binary.to_string(), |d| format!("{}.{binary}", d.package))
}

/// Parse the library types `prog` needs and fold them into it.
pub fn inject(prog: &mut Program) -> Result<(), String> {
    let needed = std::mem::take(&mut prog.library);
    if needed.0.is_empty() {
        return Ok(());
    }
    if needed.has("StackOverflowError") {
        count_frames(prog);
    }
    let mut src =
        String::from("public class __Library { public static void main(String[] a) { } }\n");
    for &i in &needed.0 {
        src.push_str(decls()[i].src);
    }
    let mut parsed =
        crate::parser::parse_library(&src).map_err(|e| format!("javars: library source: {e}"))?;
    for c in &mut parsed.classes {
        c.binary = jdk_binary(&c.binary, &needed);
    }
    prog.uses_exceptions |= parsed.uses_exceptions;
    prog.uses_functional |= parsed.uses_functional;
    crate::prelude::fold(prog, parsed);
    Ok(())
}

/// Have every method the program declares check the depth of the call stack on
/// entry, so unbounded recursion raises the `StackOverflowError` it catches.
fn count_frames(prog: &mut Program) {
    let entry = |line| {
        let check = crate::parser::native_call("frame", Vec::new(), line);
        crate::ast::Stmt::new(line, crate::ast::StmtKind::Expr(check))
    };
    let nested = prog.classes.iter_mut().flat_map(|c| &mut c.methods);
    for m in nested.chain(&mut prog.methods).filter(|m| !m.is_abstract) {
        m.body.insert(0, entry(m.line));
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Every declaration of the library compiles on its own closure: a program
    /// that names only `LocalDate` gets a unit that needs nothing it lacks.
    #[test]
    fn every_declaration_compiles_on_its_own() {
        let mut bad = Vec::new();
        for d in decls() {
            let src = format!(
                "import {}.*; public class T {{ public static void main(String[] a) {{ {} x = null; }} }}",
                d.package, d.name
            );
            if let Err(e) = crate::compile(&src) {
                bad.push(format!("{}: {e}", d.name));
            }
        }
        assert!(bad.is_empty(), "{}", bad.join("\n"));
    }

    /// No two declarations share a name, and none shadows a prelude type.
    #[test]
    fn declarations_are_distinct() {
        let mut seen = HashSet::new();
        for d in decls() {
            assert!(!d.package.is_empty(), "{} has no package", d.name);
            assert!(seen.insert(d.name), "{} is declared twice", d.name);
            assert!(!crate::prelude::is_throwable(d.name), "{}", d.name);
            assert!(!crate::prelude::is_functional(d.name), "{}", d.name);
        }
    }
}
