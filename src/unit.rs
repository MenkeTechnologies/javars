//! What a compilation unit leaves implicit, written out in its tokens before
//! the parser reads them, so that everything downstream sees the long form:
//!
//! * `import static java.lang.Math.*;` — a bare `max(a, b)` or `PI` becomes
//!   `Math.max(a, b)`, `Math.PI` ([`static_imports`]);
//! * a compact source file (JLS 7.3), whose methods stand outside any class, is
//!   wrapped in the class `java` would supply ([`compact_source`]);
//! * a `main` that is an instance method (JLS 12.1.4) gets the `static` one
//!   that creates the object and calls it ([`instance_main`]).

use crate::jdk_statics::JDK_STATICS;
use crate::lexer::{Tok, Token};
use std::collections::{HashMap, HashSet};

/// Rewrite the tokens of one unit.
pub fn expand(toks: Vec<Token>) -> Vec<Token> {
    stream_factories(instance_main(compact_source(static_imports(toks))))
}

/// `Files.newInputStream` and `newOutputStream` answer the library's byte
/// streams, which only a program that uses them should carry, so they are
/// declared with those (`Streams$`) and not in `Files`.
fn stream_factories(mut toks: Vec<Token>) -> Vec<Token> {
    for i in 2..toks.len() {
        if matches!(ident(&toks[i]), Some("newInputStream" | "newOutputStream"))
            && toks[i - 1].kind == Tok::Dot
            && ident(&toks[i - 2]) == Some("Files")
        {
            toks[i - 2].kind = name("Streams$");
        }
    }
    toks
}

fn ident(t: &Token) -> Option<&str> {
    match &t.kind {
        Tok::Ident(n) => Some(n),
        _ => None,
    }
}

fn at(line: u32, kinds: impl IntoIterator<Item = Tok>) -> Vec<Token> {
    kinds.into_iter().map(|kind| Token { kind, line }).collect()
}

fn name(n: &str) -> Tok {
    Tok::Ident(n.to_string())
}

/// The index past the `package` and `import` lines.
fn prologue_end(toks: &[Token]) -> usize {
    let mut i = 0;
    while ident(&toks[i]).is_some_and(|w| w == "package" || w == "import") {
        while !matches!(toks[i].kind, Tok::Semi | Tok::Eof) {
            i += 1;
        }
        i += usize::from(toks[i].kind == Tok::Semi);
    }
    i
}

/// The names the unit declares itself — a type, then a name, then what can
/// follow a declarator — which hide a statically imported one.
fn declared(toks: &[Token]) -> HashSet<String> {
    toks.windows(3)
        .filter(|w| {
            let typed = match &w[0].kind {
                Tok::Ident(t) => !matches!(t.as_str(), "yield" | "throw" | "assert" | "instanceof"),
                k => matches!(k, Tok::Void | Tok::RBracket) || k.generic_closers() > 0,
            };
            let ends = matches!(
                w[2].kind,
                Tok::LParen | Tok::Assign | Tok::Semi | Tok::Comma | Tok::RParen | Tok::Colon
            );
            typed && ends
        })
        .filter_map(|w| ident(&w[1]).map(str::to_string))
        .collect()
}

/// Qualify each use of a statically imported member with the class it is from.
fn static_imports(toks: Vec<Token>) -> Vec<Token> {
    let start = prologue_end(&toks);
    // The class a name is imported from, as the segments of its simple name.
    let mut from: HashMap<String, Vec<String>> = HashMap::new();
    let mut on_demand: Vec<Vec<String>> = Vec::new();
    for line in toks[..start].split(|t| t.kind == Tok::Semi) {
        let [first, second, path @ ..] = line else {
            continue;
        };
        if ident(first) != Some("import") || second.kind != Tok::Static {
            continue;
        }
        let whole = path.last().is_some_and(|t| t.kind == Tok::Star);
        let mut path: Vec<String> = path.iter().filter_map(ident).map(str::to_string).collect();
        if whole {
            on_demand.push(path);
        } else if let Some(member) = path.pop() {
            from.insert(member, path);
        }
    }
    if from.is_empty() && on_demand.is_empty() {
        return toks;
    }
    // A single-name import hides one a `.*` import brings.
    for class in on_demand {
        let full = class.join(".");
        let members = JDK_STATICS.iter().find(|(c, _)| *c == full);
        for m in members.map_or(&[][..], |(_, m)| m) {
            from.entry(m.to_string()).or_insert_with(|| class.clone());
        }
    }
    for own in declared(&toks[start..]) {
        from.remove(&own);
    }
    let mut out = Vec::with_capacity(toks.len());
    for (i, t) in toks.iter().enumerate() {
        // A selected name, a constructor and an enum constant after `case` are
        // resolved another way.
        let free = i >= start
            && !matches!(
                toks[i - 1].kind,
                Tok::Dot | Tok::ColonColon | Tok::New | Tok::Case
            )
            && !matches!(toks[i + 1..].first().map(|n| &n.kind), Some(Tok::Arrow));
        if let Some(class) = ident(t).filter(|_| free).and_then(|n| from.get(n)) {
            let simple = class
                .iter()
                .skip_while(|s| s.starts_with(|c: char| c.is_lowercase()));
            for s in simple {
                out.extend(at(t.line, [name(s), Tok::Dot]));
            }
        }
        out.push(t.clone());
    }
    out
}

/// Whether the declaration starting at `toks[0]` is a type.
fn declares_type(toks: &[Token]) -> bool {
    toks.windows(2)
        .take_while(|w| {
            !matches!(
                w[0].kind,
                Tok::LBrace | Tok::Semi | Tok::Assign | Tok::LParen
            )
        })
        .any(|w| {
            w[0].kind == Tok::Class
                || (matches!(ident(&w[0]), Some("interface" | "enum" | "record"))
                    && ident(&w[1]).is_some())
        })
}

/// Wrap a unit that declares a method or a field outside any class in the class
/// `java` declares for it, which imports the whole of `java.base`.
fn compact_source(toks: Vec<Token>) -> Vec<Token> {
    let start = prologue_end(&toks);
    let mut depth = 0;
    let mut begins = true;
    let mut compact = false;
    for (i, t) in toks.iter().enumerate().skip(start) {
        if begins && !matches!(t.kind, Tok::Semi | Tok::Eof) {
            compact |= !declares_type(&toks[i..]);
        }
        begins = false;
        match t.kind {
            Tok::LBrace => depth += 1,
            Tok::RBrace => {
                depth -= 1;
                begins = depth == 0;
            }
            Tok::Semi => begins = depth == 0,
            _ => {}
        }
    }
    if !compact {
        return toks;
    }
    let mut body = toks;
    let rest = body.split_off(start);
    let mut out = at(1, ["import", "module", "java"].map(name));
    out.extend(at(1, [Tok::Dot, name("base"), Tok::Semi]));
    out.extend(body);
    let line = rest[0].line;
    out.extend(at(
        line,
        [name("final"), Tok::Class, name("Main"), Tok::LBrace],
    ));
    let last = rest.len() - 1;
    let end = rest[last].line;
    out.extend(rest.into_iter().take(last));
    out.extend(at(end, [Tok::RBrace, Tok::Eof]));
    out
}

/// Give a unit whose only `main` is an instance method the `static` one the
/// launcher stands for: it creates the object and calls the method, renamed.
fn instance_main(mut toks: Vec<Token>) -> Vec<Token> {
    let mut depth = 0;
    let mut class = None;
    let mut member = 0;
    let mut found = None;
    for i in 0..toks.len().saturating_sub(2) {
        match &toks[i].kind {
            Tok::Class if depth == 0 => class = ident(&toks[i + 1]).map(str::to_string),
            Tok::LBrace => {
                depth += 1;
                member = i + 1;
            }
            Tok::RBrace => {
                depth -= 1;
                member = i + 1;
            }
            Tok::Semi => member = i + 1,
            Tok::Void if ident(&toks[i + 1]) == Some("main") && toks[i + 2].kind == Tok::LParen => {
                if toks[member..i].iter().any(|t| t.kind == Tok::Static) {
                    return toks;
                }
                if depth == 1 && found.is_none() {
                    found = class.clone().map(|c| (member, i, c));
                }
            }
            _ => {}
        }
    }
    let Some((member, i, class)) = found else {
        return toks;
    };
    let takes_args = toks[i + 3].kind != Tok::RParen;
    toks[i + 1].kind = name("main$");
    let line = toks[i].line;
    let mut entry = vec![
        Tok::Public,
        Tok::Static,
        Tok::Void,
        name("main"),
        Tok::LParen,
        name("String"),
        Tok::LBracket,
        Tok::RBracket,
        name("args"),
        Tok::RParen,
    ];
    // Whatever the method `throws`, the launcher lets through.
    entry.extend([name("throws"), name("Throwable"), Tok::LBrace, Tok::New]);
    entry.extend([name(&class), Tok::LParen, Tok::RParen, Tok::Dot]);
    entry.extend([name("main$"), Tok::LParen]);
    entry.extend(takes_args.then(|| name("args")));
    entry.extend([Tok::RParen, Tok::Semi, Tok::RBrace]);
    toks.splice(member..member, at(line, entry));
    toks
}
