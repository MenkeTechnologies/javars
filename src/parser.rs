//! A recursive-descent arser with precedence-climbing for expressions.
//!
//! Grammar: a compilation unit is one or more `class`/`interface` declarations;
//! javars locates `public static void main(String[] args) { <body> }` as the
//! entry and parses every other member (fields, constructors, static and
//! instance methods) into the AST. Statements cover local decls, assignments,
//! `if`/`while`/`do`/`for` (C-style and enhanced)/`switch`, labeled
//! `break`/`continue`, `return`, `try`/`catch`/`finally`, `throw`,
//! `System.out.print[ln]`, and post-inc/dec.

use crate::ast::*;
use crate::lexer::{Tok, Token};

/// Parse Java `src` into a [`Program`].
pub fn parse(src: &str) -> Result<Program, String> {
    parse_unit(src, false)
}

/// Parse a unit of [`crate::jdklib`], whose loops are never time-sliced: the
/// library relies on running uninterrupted between the points it blocks at.
pub fn parse_library(src: &str) -> Result<Program, String> {
    parse_unit(src, true)
}

fn parse_unit(src: &str, is_library: bool) -> Result<Program, String> {
    let mut tokens = crate::lexer::lex(src)?;
    if !is_library {
        tokens = crate::unit::expand(tokens);
    }
    let mut p = Parser {
        toks: tokens,
        pos: 0,
        uses_exceptions: false,
        uses_functional: false,
        switch_expr_depth: 0,
        type_params: Vec::new(),
        enclosing: Vec::new(),
        local_binary: None,
        local_counts: std::collections::HashMap::new(),
        local_methods: Vec::new(),
        local_classes: Vec::new(),
        scope: Vec::new(),
        local_captures: std::collections::HashMap::new(),
        inner_of: None,
        enclosing_names: Vec::new(),
        in_static: false,
        enclosing_enum: None,
        anon_supers: Vec::new(),
        class_names: std::collections::HashSet::new(),
        last_targs: Vec::new(),
        last_targs_wildcard: false,
        last_super_slots: Vec::new(),
        library: crate::jdklib::Needed::default(),
        threads: false,
        monitors: 0,
    };
    // The names declared as classes (not interfaces) anywhere in the unit, so
    // an anonymous class can tell a superclass from an interface even when the
    // type is declared after the `new` that names it.
    let mut declared = std::collections::HashSet::new();
    for w in p.toks.windows(2) {
        if let (Tok::Class, Tok::Ident(n)) = (&w[0].kind, &w[1].kind) {
            p.class_names.insert(n.clone());
        }
        if let (Tok::Ident(kw), Tok::Ident(n)) = (&w[0].kind, &w[1].kind) {
            if kw == "enum" || kw == "record" {
                p.class_names.insert(n.clone());
            }
            if kw == "interface" {
                declared.insert(n.clone());
            }
        }
    }
    declared.extend(p.class_names.iter().cloned());
    // The JDK types javars supplies as Java source, by the names the unit uses.
    // `Object`'s monitor methods need the thread runtime whether or not the
    // program ever names `Thread`.
    let monitors = p
        .toks
        .windows(2)
        .any(|w| matches!((&w[0].kind, &w[1].kind), (Tok::Ident(n), Tok::LParen) if is_monitor_method(n)))
        .then_some("Monitor$");
    let idents = p.toks.iter().filter_map(|t| match &t.kind {
        Tok::Ident(n) => Some(n.as_str()),
        _ => None,
    });
    let imports = crate::jdklib::Imports::of(&p.toks);
    p.library = crate::jdklib::closure(idents.chain(monitors), &imports, &declared);
    p.class_names
        .extend(p.library.class_names().map(str::to_string));
    p.threads = !is_library && p.library.has("Thread");
    p.program()
}

/// The names of `Object`'s monitor methods.
fn is_monitor_method(name: &str) -> bool {
    matches!(name, "wait" | "notify" | "notifyAll")
}

/// Whether a call is one of `Object`'s monitor methods, which are `final`: no
/// class can declare another of the same name and arity, while the `notify(e)`
/// of an observer is an ordinary method.
fn is_monitor_call(name: &str, argc: usize) -> bool {
    matches!((name, argc), ("wait", 0 | 1) | ("notify" | "notifyAll", 0))
}

/// `on.wait(…)` / `on.notify()` as the static of `Monitor$` that runs it.
fn monitor_call(name: &str, on: Expr, mut args: Vec<Expr>, line: u32) -> Expr {
    args.insert(0, on);
    Expr::MethodCall {
        recv: Box::new(Expr::Var("Monitor$".to_string())),
        method: name.to_string(),
        args,
        line,
    }
}

/// A call of `Native$.method(args)`, the pseudo-class through which the thread
/// runtime (`src/host/threads.rs`) is reached.
pub(crate) fn native_call(method: &str, args: Vec<Expr>, line: u32) -> Expr {
    Expr::MethodCall {
        recv: Box::new(Expr::Var("Native$".to_string())),
        method: method.to_string(),
        args,
        line,
    }
}

/// One entry of a try-with-resources header. `decl` is the declared type and
/// initializer (`Type r = expr`); a bare `try (r)` naming an already-declared
/// variable carries `None` and only contributes the `close()` call.
struct Resource {
    decl: Option<(String, Expr)>,
    name: String,
    line: u32,
}

/// The located entry point: the class declaring `main`, its body, and the name
/// it gives its `String[]` parameter (if it declares one).
struct Entry {
    class_name: String,
    body: Vec<Stmt>,
    param: Option<String>,
}

struct Parser {
    toks: Vec<Token>,
    pos: usize,
    /// Set when a `try`, a `throw`, or a `new` of a modeled `java.lang`
    /// throwable is parsed — the signal that this unit needs the exception
    /// prelude and the compiler's exception lowering (see
    /// [`crate::ast::Program::uses_exceptions`]).
    uses_exceptions: bool,
    /// Set when a lambda, a method reference, or a declared
    /// `java.util.function` type is parsed — the signal that this unit needs the
    /// functional-interface prelude (see
    /// [`crate::ast::Program::uses_functional`]).
    uses_functional: bool,
    /// How many arrow-`switch` arm bodies enclose the cursor. `yield` is a
    /// keyword only inside one; everywhere else it is an ordinary identifier,
    /// which is Java's contextual rule (a variable or method named `yield`
    /// predates the keyword and must keep working).
    switch_expr_depth: usize,
    /// The type-parameter names in scope at the cursor — a `class Box<T>`'s and
    /// the enclosing method's, pushed at the declaration and popped after its
    /// body.
    ///
    /// Java erases these, and javars erases them too, but erasing by *dropping
    /// the name* leaves the raw text behind — so in a program where a type
    /// variable and a class share a name, `T get()` was read as returning the
    /// class. The parity harness writes exactly that shape (`public class T`
    /// holding `interface Gen<T> { T get(); }`), and it made `g.get().length()`
    /// the hard error ``class `T` has no method `length` ``. A name in this set
    /// erases to `Object` instead, which is what Java's own erasure produces
    /// for an unbounded parameter and which leaves the call to dispatch on the
    /// receiver at run time.
    type_params: Vec<String>,
    /// The type arguments of the type [`Parser::type_name`] read last, in
    /// [`crate::ast::generic_parts`] form — what a declaration site copies into
    /// its `targs`.
    last_targs: Vec<String>,
    /// Whether a top-level argument of [`Parser::last_targs`] was a wildcard.
    last_targs_wildcard: bool,
    /// The positions of its lower-bounded wildcard arguments (`? super X`).
    last_super_slots: Vec<usize>,
    /// The binary names of the type declarations enclosing the cursor,
    /// innermost last — what a local type declared in a method body is named
    /// after.
    enclosing: Vec<String>,
    /// The binary name the next [`Parser::parse_class`] takes instead of
    /// deriving one, set for a local type (`T$1Point`).
    local_binary: Option<String>,
    /// How many local types of each simple name the outermost class holds so
    /// far, which is the number `javac` puts in the binary name.
    local_counts: std::collections::HashMap<(String, String), usize>,
    /// Local types, and the `static` methods they declare, hoisted out of the
    /// method bodies that declared them and added to the program at the end.
    local_methods: Vec<Method>,
    local_classes: Vec<Class>,
    /// The locals and parameters in scope at the cursor, innermost last, as
    /// `(name, declared type)` — what a local class declared here can capture.
    scope: Vec<(String, String)>,
    /// The captured locals of each local class parsed so far, by binary name,
    /// so a local class extending another captures what its superclass does.
    local_captures: std::collections::HashMap<String, Vec<Param>>,
    /// The enclosing class's name, set just before an inner member class is
    /// parsed and taken by [`Parser::parse_class`].
    inner_of: Option<String>,
    /// The simple names of the classes enclosing the cursor, innermost last
    /// (the names [`Parser::enclosing`] holds the binary names of).
    enclosing_names: Vec<String>,
    /// True while the cursor is in a `static` method body (or `main`), where a
    /// local class has no enclosing instance.
    in_static: bool,
    /// The innermost enum whose body (constant bodies included) the cursor
    /// is in.
    enclosing_enum: Option<String>,
    /// The anonymous classes lifted to real classes, as `(binary name, the type
    /// after `new`)`. Whether that type is a class to extend or an interface to
    /// implement is only known once every declaration is parsed — a top-level
    /// interface may be declared after the `main` that instantiates it — so
    /// [`Parser::program`] settles it at the end.
    anon_supers: Vec<(String, String)>,
    /// Every type the unit declares as a `class`, `enum`, or `record`.
    class_names: std::collections::HashSet<String>,
    /// The JDK types javars supplies as Java source that this unit needs.
    library: crate::jdklib::Needed,
    /// True when the unit can start a thread, so a monitor has to be held and
    /// a loop that waits on another thread has to let it run.
    threads: bool,
    /// How many `synchronized` regions have been lowered, for their locals.
    monitors: usize,
}

impl Parser {
    fn peek(&self) -> &Tok {
        &self.toks[self.pos].kind
    }

    fn line(&self) -> u32 {
        self.toks[self.pos].line
    }

    fn advance(&mut self) -> Tok {
        let t = self.toks[self.pos].kind.clone();
        if self.pos < self.toks.len() - 1 {
            self.pos += 1;
        }
        t
    }

    fn eat(&mut self, want: &Tok) -> Result<(), String> {
        if std::mem::discriminant(self.peek()) == std::mem::discriminant(want) {
            self.advance();
            Ok(())
        } else {
            Err(format!(
                "javars: expected {want} but found {} on line {}",
                self.peek(),
                self.line()
            ))
        }
    }

    fn is(&self, t: &Tok) -> bool {
        std::mem::discriminant(self.peek()) == std::mem::discriminant(t)
    }

    /// A compilation unit: one or more top-level classes. Locates the class
    /// declaring `public static void main(String[] args)` (the entry) and
    /// flattens every class (top-level siblings and nested `static` classes)
    /// into [`Program::classes`]. Leading `import`/`package` lines are tolerated.
    fn program(&mut self) -> Result<Program, String> {
        // Skip package/import prologue lines.
        loop {
            match self.peek() {
                Tok::Ident(w) if w == "package" || w == "import" => {
                    while !self.is(&Tok::Semi) && !self.is(&Tok::Eof) {
                        self.advance();
                    }
                    self.eat(&Tok::Semi)?;
                }
                _ => break,
            }
        }
        let mut entry: Option<Entry> = None;
        let mut methods = Vec::new();
        let mut classes = Vec::new();
        // Top-level type declarations, in sequence.
        while !self.is(&Tok::Eof) {
            self.parse_class(None, &mut entry, &mut methods, &mut classes)?;
        }
        methods.append(&mut self.local_methods);
        classes.append(&mut self.local_classes);
        // An anonymous class's synthesized constructor forwards its arguments
        // to `super(…)`, and javac types its parameters as the superclass
        // constructor it selected. With every class now parsed, the superclass
        // constructor of the same arity supplies them; when there is none, or
        // more than one, the erased `Object` stands.
        for (anon, sup) in std::mem::take(&mut self.anon_supers) {
            let Some(sup_cl) = classes.iter().find(|c| c.name == sup) else {
                continue;
            };
            let own = sup_cl.captures.len();
            let Some(anon_cl) = classes.iter().find(|c| c.name == anon) else {
                continue;
            };
            let nargs = anon_cl.ctors[0].params.len() - anon_cl.captures.len();
            let mut fits = sup_cl
                .ctors
                .iter()
                .filter(|c| c.params.len() - own == nargs);
            let (Some(fit), None) = (fits.next(), fits.next()) else {
                continue;
            };
            let tys: Vec<String> = fit.params[..nargs].iter().map(|p| p.ty.clone()).collect();
            if let Some(anon_cl) = classes.iter_mut().find(|c| c.name == anon) {
                for (p, ty) in anon_cl.ctors[0].params.iter_mut().zip(tys) {
                    p.ty = ty;
                }
            }
        }
        // javac names an enum constant's body `Enum$1`, `Enum$2`, … in
        // declaration order. The synthetic subclass is minted under another name
        // while parsing, so its binary name is assigned once the enum's own is
        // known.
        let numbered: Vec<(String, String)> = classes
            .iter()
            .flat_map(|c| {
                c.enum_constants
                    .iter()
                    .filter_map(|k| k.body_class.as_ref())
                    .enumerate()
                    .map(|(i, body)| (body.clone(), format!("{}${}", c.binary, i + 1)))
            })
            .collect();
        for (body, binary) in numbered {
            if let Some(cl) = classes.iter_mut().find(|c| c.name == body) {
                cl.binary = binary;
            }
        }
        match entry {
            Some(entry) => Ok(Program {
                class_name: entry.class_name,
                main: entry.body,
                main_param: entry.param,
                methods,
                classes,
                uses_exceptions: self.uses_exceptions,
                uses_functional: self.uses_functional,
                library: std::mem::take(&mut self.library),
            }),
            None => Err(
                "javars: no class declares `public static void main(String[] args)`".to_string(),
            ),
        }
    }

    /// Parse one `[modifiers] class Name [extends Super] { members }`. The entry
    /// `main` body (when present) is written to `entry`; `static` methods go to
    /// the flat `methods` pool; the class itself (with its fields, constructors,
    /// and instance methods) is pushed to `classes`. Nested classes recurse into
    /// the same three sinks (flattened namespace).
    fn parse_class(
        &mut self,
        enclosing: Option<&str>,
        entry: &mut Option<Entry>,
        methods: &mut Vec<Method>,
        classes: &mut Vec<Class>,
    ) -> Result<(), String> {
        // Set by the enclosing class when this is an inner member class.
        let inner_of = self.inner_of.take();
        // modifiers (`public`, `static`, and the ident-form ones — see
        // [`class_modifier_len`], which also spells `non-sealed`)
        let mut is_sealed = false;
        let mut is_abstract = false;
        loop {
            let n = class_modifier_len(&self.toks, self.pos);
            if n == 0 {
                break;
            }
            is_sealed |=
                n == 1 && matches!(&self.toks[self.pos].kind, Tok::Ident(w) if w == "sealed");
            is_abstract |=
                n == 1 && matches!(&self.toks[self.pos].kind, Tok::Ident(w) if w == "abstract");
            self.pos += n;
        }
        let line = self.line();
        // `class Name`, `interface Name`, or `enum Name`. Neither `interface`
        // nor `enum` is a reserved token in this lexer, so both are matched by
        // name here.
        let is_interface = matches!(self.peek(), Tok::Ident(w) if w == "interface");
        let is_enum = matches!(self.peek(), Tok::Ident(w) if w == "enum");
        let is_record = self.at_record();
        if is_interface || is_enum || is_record {
            self.advance();
        } else {
            self.eat(&Tok::Class)?;
        }
        let name = self.ident()?;
        // Java's binary name nests with `$`; the enclosing declaration passes
        // down its own binary name, so a doubly-nested type is `A$B$C`.
        let binary = match (self.local_binary.take(), enclosing) {
            (Some(local), _) => local,
            (None, Some(outer)) => format!("{outer}${name}"),
            (None, None) => name.clone(),
        };
        self.enclosing.push(binary.clone());
        self.enclosing_names.push(name.clone());
        let saved_enum = self.enclosing_enum.clone();
        if is_enum {
            self.enclosing_enum = Some(name.clone());
        }
        // Optional generic type-parameter declaration `<T>`, `<T extends X>`,
        // `<K, V>` — erased, but the names stay in scope for the body so a
        // parameter that shadows a class name is not read as that class.
        let class_generics = self.declare_generics();
        // A record's header carries its components: `record Point(int x, int y)`.
        let components = if is_record {
            self.eat(&Tok::LParen)?;
            let ps = self.params()?;
            self.eat(&Tok::RParen)?;
            ps
        } else {
            Vec::new()
        };
        // `extends`: a class has a single superclass; an interface may extend
        // several interfaces (collected as `interfaces`).
        let mut superclass = None;
        let mut interfaces = Vec::new();
        let mut super_targs = Vec::new();
        let mut interface_targs: Vec<Vec<String>> = Vec::new();
        if matches!(self.peek(), Tok::Ident(w) if w == "extends") {
            self.advance();
            loop {
                let sup = self.type_name()?;
                // `class MyEx extends RuntimeException { … }` needs the modeled
                // throwable hierarchy just as much as a `throw` does — the
                // superclass is where `detailMessage`, `getMessage()` and
                // `toString()` come from. Without this, the prelude was skipped
                // for a program that only *subclasses* an exception, the
                // `extends` dangled, and `e.getMessage()` was "class `MyEx` has
                // no method `getMessage`" while `println(e)` rendered the
                // `Object` default `T$MyEx@1` instead of `T$MyEx: b`.
                if crate::prelude::is_throwable(&sup) {
                    self.uses_exceptions = true;
                }
                if is_interface {
                    interfaces.push(sup);
                    interface_targs.push(self.last_targs.clone());
                } else {
                    super_targs = self.last_targs.clone();
                    superclass = Some(sup);
                }
                if self.is(&Tok::Comma) {
                    self.advance();
                } else {
                    break;
                }
            }
        }
        // `implements I, J` (classes only).
        if matches!(self.peek(), Tok::Ident(w) if w == "implements") {
            self.advance();
            loop {
                interfaces.push(self.type_name()?);
                interface_targs.push(self.last_targs.clone());
                if self.is(&Tok::Comma) {
                    self.advance();
                } else {
                    break;
                }
            }
        }
        // `permits A, B` — a `sealed` type's list of allowed subtypes, which a
        // `switch` over the type reads to decide whether it is exhaustive.
        let mut permits = Vec::new();
        if matches!(self.peek(), Tok::Ident(w) if w == "permits") {
            self.advance();
            loop {
                permits.push(self.type_name()?);
                if self.is(&Tok::Comma) {
                    self.advance();
                } else {
                    break;
                }
            }
        }
        self.eat(&Tok::LBrace)?;

        let mut fields = Vec::new();
        let mut static_fields = Vec::new();
        let mut static_init = Vec::new();
        let mut inst_init = Vec::new();
        let mut ctors = Vec::new();
        let mut inst_methods = Vec::new();
        // An `enum` body opens with its constant list; the ordinary members (if
        // any) follow the `;` that terminates it.
        let enum_constants = if is_enum {
            self.enum_constants(&name, classes)?
        } else {
            Vec::new()
        };
        while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
            if let Some(body) = self.try_static_block()? {
                static_init.extend(body);
            } else if let Some(found) = self.try_main()? {
                *entry = Some(Entry {
                    class_name: name.clone(),
                    ..found
                });
            } else if self.at_nested_class() {
                // A member `class` without `static`, in a class, enum, or
                // record body, is *inner*: it holds its enclosing instance.
                // Interface members, and nested records, enums, and
                // interfaces, are implicitly `static` (JLS 8.1.3, 9.5).
                if !is_interface && self.at_inner_class() {
                    self.inner_of = Some(name.clone());
                }
                self.parse_class(Some(&binary), entry, methods, classes)?;
            } else if let Some(c) = self.try_compact_ctor(&name, is_record, &components)? {
                ctors.push(c);
            } else if let Some(c) = self.try_ctor(&name)? {
                ctors.push(c);
            } else if let Some((m, is_static)) = self.try_any_method(&name)? {
                if is_static {
                    methods.push(m);
                } else {
                    inst_methods.push(m);
                }
            } else if let Some((fs, is_static)) = self.try_fields()? {
                // Every field of an interface is implicitly `public static
                // final` (JLS 9.3): `interface G { String P = "x"; }` declares a
                // constant, read as `G.P`, as a bare `P` in the interface's own
                // methods, and as a bare `P` in every implementing class.
                if is_static || is_interface {
                    static_declaration(fs, &mut static_fields, &mut static_init);
                } else {
                    instance_declaration(fs, &mut fields, &mut inst_init);
                }
            } else if self.is(&Tok::LBrace) {
                // A bare `{ … }` at member position is an instance initializer
                // (JLS 8.6). It runs on every new instance in textual order with
                // the field initializers; `skip_member` used to drop it, which
                // silently lost everything it did.
                self.advance();
                inst_init.extend(self.block()?);
            } else {
                self.skip_member()?;
            }
        }
        self.enclosing.pop();
        self.enclosing_names.pop();
        self.enclosing_enum = saved_enum;
        self.eat(&Tok::RBrace)?;
        if is_enum {
            enum_members(line, &name, &mut fields, &mut inst_methods);
        }
        if is_record {
            record_members(
                line,
                &name,
                &components,
                &mut fields,
                &mut ctors,
                &mut inst_methods,
            );
        }
        let type_params = self.type_params[self.type_params.len() - class_generics..].to_vec();
        self.undeclare_generics(class_generics);
        classes.push(Class {
            type_params,
            super_targs,
            interface_targs,
            is_sealed,
            is_abstract,
            permits,
            name,
            binary,
            superclass,
            interfaces,
            is_interface,
            is_enum,
            is_record,
            enum_constants,
            fields,
            static_fields,
            static_init,
            inst_init,
            ctors,
            methods: inst_methods,
            captures: Vec::new(),
            line,
        });
        if let (Some(outer), Some(cl)) = (inner_of, classes.last_mut()) {
            let this0 = Param {
                targs: Vec::new(),
                super_slots: Vec::new(),
                wildcard: false,
                ty: outer,
                name: OUTER_THIS.to_string(),
                varargs: false,
                is_final: false,
            };
            attach_captures(cl, vec![this0], 0);
        }
        Ok(())
    }

    /// Parse a `static { … }` initializer block, returning its statements. The
    /// cursor is restored and `None` returned when the member is something else.
    fn try_static_block(&mut self) -> Result<Option<Vec<Stmt>>, String> {
        if !(matches!(self.peek(), Tok::Static)
            && matches!(self.toks[self.pos + 1].kind, Tok::LBrace))
        {
            return Ok(None);
        }
        self.advance(); // static
        self.advance(); // {
        Ok(Some(self.block()?))
    }

    /// Parse an `enum` body's constant list (the cursor just past `{`), and give
    /// the type the state and accessors every enum has.
    ///
    /// javars models an enum as an ordinary class with two synthesized fields —
    /// `#name` and `#ordinal`, whose `#` is not a legal Java identifier char, so
    /// they cannot collide with a user field — plus the `name()`, `ordinal()`,
    /// and `toString()` bodies that read them. The compiler builds one instance
    /// per constant before `main` runs (see `Compiler::emit_enum_prologue`), so
    /// everything else (virtual dispatch, `instanceof`, reference `==`, arrays)
    /// applies unchanged.
    ///
    /// A constant may carry constructor arguments (`EARTH(5.97e24)`), a class
    /// body (`PLUS { int apply(…) { … } }`), or both. Java specifies a constant
    /// with a body as an anonymous *subclass* of the enum, so the body is
    /// parsed into a real synthetic class pushed onto `classes`; its overrides
    /// are then reached by the same virtual dispatch every other subclass uses.
    fn enum_constants(
        &mut self,
        name: &str,
        classes: &mut Vec<Class>,
    ) -> Result<Vec<EnumConstant>, String> {
        let mut constants = Vec::new();
        while matches!(self.peek(), Tok::Ident(_)) {
            let line = self.line();
            let c = self.ident()?;
            let args = if self.is(&Tok::LParen) {
                self.call_args()?
            } else {
                Vec::new()
            };
            let body_class = if self.is(&Tok::LBrace) {
                self.advance();
                let cl = self.enum_constant_body(name, &c, line)?;
                let cname = cl.name.clone();
                classes.push(cl);
                Some(cname)
            } else {
                None
            };
            constants.push(EnumConstant {
                name: c,
                line,
                args,
                body_class,
            });
            if self.is(&Tok::Comma) {
                self.advance();
            } else {
                break;
            }
        }
        // The `;` is optional when the body holds nothing but constants.
        if self.is(&Tok::Semi) {
            self.advance();
        }
        Ok(constants)
    }

    /// Parse an enum constant's `{ … }` body (the cursor just past the `{`) into
    /// the synthetic subclass that models it. A constant body may declare fields
    /// and methods but no constructor — the enum's own constructor runs against
    /// the arguments the constant supplied.
    fn enum_constant_body(
        &mut self,
        enum_name: &str,
        constant: &str,
        line: u32,
    ) -> Result<Class, String> {
        let name = enum_body_class(enum_name, constant);
        let mut fields = Vec::new();
        let mut static_fields = Vec::new();
        let mut static_init = Vec::new();
        let mut inst_init = Vec::new();
        let mut methods = Vec::new();
        while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
            if let Some((m, _)) = self.try_any_method(&name)? {
                methods.push(m);
            } else if let Some((fs, is_static)) = self.try_fields()? {
                if is_static {
                    static_declaration(fs, &mut static_fields, &mut static_init);
                } else {
                    instance_declaration(fs, &mut fields, &mut inst_init);
                }
            } else if self.is(&Tok::LBrace) {
                // An instance initializer: the body is an anonymous class, so
                // it runs after the enum's constructor with the field
                // initializers, in textual order (JLS 8.9.1, 15.9.5.1).
                self.advance();
                inst_init.extend(self.block()?);
            } else {
                return Err(format!(
                    "javars: unsupported member in the body of enum constant `{enum_name}.{constant}` (line {})",
                    self.line()
                ));
            }
        }
        self.eat(&Tok::RBrace)?;
        Ok(Class {
            type_params: Vec::new(),
            super_targs: Vec::new(),
            interface_targs: Vec::new(),
            is_sealed: false,
            is_abstract: false,
            permits: Vec::new(),
            // An enum constant body is a synthetic subclass javars mints; Java
            // names its own `Outer$Enum$1`, which is a counter this frontend does
            // not model, so the synthetic name stands in.
            binary: name.clone(),
            name,
            superclass: Some(enum_name.to_string()),
            interfaces: Vec::new(),
            is_interface: false,
            is_enum: false,
            // The body of an enum constant is an anonymous subclass of the enum,
            // never a record of its own.
            is_record: false,
            enum_constants: Vec::new(),
            fields,
            static_fields,
            static_init,
            inst_init,
            ctors: Vec::new(),
            methods,
            captures: Vec::new(),
            line,
        })
    }
}

/// True when `toks[j]` starts a `record Name(` header.
/// How many tokens the class-declaration modifier at `j` spans, or 0 when there
/// is none.
///
/// Most modifiers are one token. `non-sealed` is three — the lexer has no
/// hyphenated identifier, so it arrives as `non`, `-`, `sealed` — which is the
/// reason this answers a length rather than a bool.
///
/// `sealed` and `non-sealed` are contextual keywords: a variable named `sealed`
/// is still legal Java, so only the *declaration* position reads them as
/// modifiers, which is exactly where this is asked.
/// Give `cl` its captured values: a `final` field for each capture from
/// `own_from` on (the earlier ones are fields of a capturing superclass
/// already), and every capture as a trailing parameter of every constructor —
/// synthesizing the no-argument one a class that declares none would have.
/// A local class captures enclosing locals (`Parser::capture_locals`); an
/// inner member class captures its enclosing instance as [`OUTER_THIS`].
fn attach_captures(cl: &mut Class, captures: Vec<Param>, own_from: usize) {
    for c in &captures[own_from..] {
        cl.fields.push(FieldDecl {
            targs: Vec::new(),
            super_slots: Vec::new(),
            wildcard: false,
            ty: c.ty.clone(),
            name: c.name.clone(),
            is_final: true,
            init: None,
            line: cl.line,
            has_init: false,
            init_pos: 0,
        });
    }
    if cl.ctors.is_empty() {
        cl.ctors.push(Ctor {
            params: Vec::new(),
            body: Vec::new(),
            line: cl.line,
            end_line: cl.line,
            implicit: true,
        });
    }
    for ctor in &mut cl.ctors {
        ctor.params.extend(captures.iter().cloned());
    }
    cl.captures.extend(captures);
}

/// The index one past the last token of the block enclosing `from`: the
/// first `}` that closes a brace opened before `from`, or the end of input.
/// `e`, an anonymous class javars lowered to something else (a closure, or
/// the collection a double-brace initializer fills), marked with the binary
/// name `javac` gives the class: the compiler lowers `e` and records the name
/// for `getClass()` ([`crate::host::JCLASS_NAME`]).
fn anonymous_named(e: Expr, binary: String, line: u32) -> Expr {
    Expr::Call {
        name: ANON_CLASS_CALL.to_string(),
        args: vec![e, Expr::Str(binary)],
        line,
    }
}

/// The internal call `anonymous_named` builds; `#` keeps it out of reach of
/// a Java identifier.
pub const ANON_CLASS_CALL: &str = "#anon_class";

fn block_end(toks: &[Token], from: usize) -> usize {
    let mut depth = 0usize;
    for (k, t) in toks.iter().enumerate().skip(from) {
        match t.kind {
            Tok::LBrace => depth += 1,
            Tok::RBrace if depth == 0 => return k,
            Tok::RBrace => depth -= 1,
            _ => {}
        }
    }
    toks.len()
}

fn class_modifier_len(toks: &[Token], j: usize) -> usize {
    if matches!(toks[j].kind, Tok::Public | Tok::Static) {
        return 1;
    }
    let word = match &toks[j].kind {
        Tok::Ident(w) => w.as_str(),
        _ => return 0,
    };
    if word == "non"
        && matches!(toks.get(j + 1).map(|t| &t.kind), Some(Tok::Minus))
        && matches!(toks.get(j + 2).map(|t| &t.kind), Some(Tok::Ident(w)) if w == "sealed")
    {
        return 3;
    }
    usize::from(matches!(
        word,
        "final" | "abstract" | "sealed" | "private" | "protected" | "strictfp"
    ))
}

fn record_at(toks: &[Token], j: usize) -> bool {
    matches!(&toks[j].kind, Tok::Ident(w) if w == "record")
        && matches!(toks.get(j + 1).map(|t| &t.kind), Some(Tok::Ident(_)))
        && matches!(
            toks.get(j + 2).map(|t| &t.kind),
            Some(Tok::LParen | Tok::Lt)
        )
}

/// Give a `record` the members Java derives from its component list: one final
/// field per component, the canonical constructor, the component accessors, and
/// `toString`/`equals`. Anything the body declares itself wins — a record that
/// writes its own `toString()` keeps it.
///
/// Called once per record declaration, after its own members are parsed.
/// How a `record`'s derived `equals` compares one component, which is not `==`
/// for two of the three kinds.
///
/// JLS 8.10.3: the derived `equals` compares a `float` component with
/// `Float.compare(…) == 0`, a `double` with `Double.compare(…) == 0`, any other
/// primitive with `==`, and a reference with `Objects.equals`. The two special
/// cases are not pedantry — `Double.compare` is a *total* order, so
/// `new D(Double.NaN).equals(new D(Double.NaN))` is `true` and
/// `new D(0.0).equals(new D(-0.0))` is `false`, both the opposite of what `==`
/// answers. `Objects.equals` reaches a component class's own `equals`, where
/// `==` would compare handles; for a `String` component the two agree already
/// (javars's `==` on strings is by value) and for an array component they agree
/// too (arrays inherit identity `equals`), but routing every reference through
/// one rule is the rule Java states.
fn component_eq(ty: &str, mine: Expr, theirs: Expr, line: u32) -> Expr {
    match ty {
        "float" | "double" => {
            let owner = if ty == "float" { "Float" } else { "Double" };
            Expr::Binary {
                op: BinOp::Eq,
                lhs: Box::new(Expr::MethodCall {
                    recv: Box::new(Expr::Var(owner.to_string())),
                    method: "compare".to_string(),
                    args: vec![mine, theirs],
                    line,
                }),
                rhs: Box::new(Expr::Int(0)),
            }
        }
        "int" | "long" | "short" | "byte" | "char" | "boolean" => Expr::Binary {
            op: BinOp::Eq,
            lhs: Box::new(mine),
            rhs: Box::new(theirs),
        },
        _ => Expr::MethodCall {
            recv: Box::new(Expr::Var("Objects".to_string())),
            method: "equals".to_string(),
            args: vec![mine, theirs],
            line,
        },
    }
}

/// How a `record`'s derived `hashCode` hashes one component.
///
/// Each primitive goes through its own wrapper's `hashCode(x)` static, because
/// the widths disagree: `Float.hashCode(1.5f)` and `Double.hashCode(1.5)` are
/// different numbers, and `Long.hashCode` folds its two halves where
/// `Integer.hashCode` is the value. A reference component contributes its own
/// `hashCode()`, or 0 when it is `null` — which is what makes
/// `new S(null).hashCode()` 0 rather than a `NullPointerException`.
fn component_hash(ty: &str, value: Expr, line: u32) -> Expr {
    let wrapper = match ty {
        "int" | "short" | "byte" => "Integer",
        "long" => "Long",
        "float" => "Float",
        "double" => "Double",
        "boolean" => "Boolean",
        "char" => "Character",
        _ => {
            return Expr::Ternary {
                cond: Box::new(Expr::Binary {
                    op: BinOp::Eq,
                    lhs: Box::new(value.clone()),
                    rhs: Box::new(Expr::Var("null".to_string())),
                }),
                then: Box::new(Expr::Int(0)),
                els: Box::new(Expr::MethodCall {
                    recv: Box::new(value),
                    method: "hashCode".to_string(),
                    args: Vec::new(),
                    line,
                }),
            }
        }
    };
    Expr::MethodCall {
        recv: Box::new(Expr::Var(wrapper.to_string())),
        method: "hashCode".to_string(),
        args: vec![value],
        line,
    }
}

fn record_members(
    line: u32,
    name: &str,
    components: &[Param],
    fields: &mut Vec<FieldDecl>,
    ctors: &mut Vec<Ctor>,
    methods: &mut Vec<Method>,
) {
    for c in components {
        fields.push(FieldDecl {
            targs: c.targs.clone(),
            super_slots: c.super_slots.clone(),
            wildcard: c.wildcard,
            ty: c.ty.clone(),
            name: c.name.clone(),
            init: None,
            // A record's component field IS final in Java, but it holds a
            // constructor argument rather than a constant expression, so it is
            // never a *constant variable* and folding must not reach it.
            is_final: false,
            line,
            has_init: false,
            init_pos: 0,
        });
    }
    // The canonical constructor assigns each component to its field. A compact
    // constructor already contributed its validation body under the same
    // parameter list, so the assignments are appended to it — Java's order.
    let assigns: Vec<Stmt> = components
        .iter()
        .map(|c| {
            Stmt::new(
                line,
                StmtKind::FieldAssign {
                    recv: Expr::This,
                    name: c.name.clone(),
                    op: AssignOp::Assign,
                    value: Expr::Var(c.name.clone()),
                },
            )
        })
        .collect();
    let param_tys: Vec<&str> = components.iter().map(|c| c.ty.as_str()).collect();
    match ctors.iter_mut().find(|c| {
        c.params
            .iter()
            .map(|p| p.ty.as_str())
            .eq(param_tys.iter().copied())
    }) {
        Some(canonical) => canonical.body.extend(assigns),
        None => ctors.push(Ctor {
            params: components.to_vec(),
            body: assigns,
            line,
            end_line: line,
            implicit: true,
        }),
    }
    // One accessor per component.
    for c in components {
        if methods
            .iter()
            .any(|m| m.name == c.name && m.params.is_empty())
        {
            continue;
        }
        methods.push(Method {
            ret_targs: c.targs.clone(),
            ret_super_slots: c.super_slots.clone(),
            ret_wildcard: c.wildcard,
            name: c.name.clone(),
            owner: name.to_string(),
            params: Vec::new(),
            ret: c.ty.clone(),
            body: vec![Stmt::new(
                line,
                StmtKind::Return(Some(Expr::Field {
                    recv: Box::new(Expr::This),
                    name: c.name.clone(),
                })),
            )],
            is_abstract: false,
            access: Access::Public,
            line,
        });
    }
    // `toString()` → `Point[x=1, y=2]`.
    if !methods
        .iter()
        .any(|m| m.name == "toString" && m.params.is_empty())
    {
        // Java renders the *simple* name; a local record is declared under its
        // binary name (`T$1Point`), so the prefix and ordinal are dropped.
        let simple = name.rsplit('$').next().unwrap_or(name);
        let simple = simple.trim_start_matches(|c: char| c.is_ascii_digit());
        let mut text = Expr::Str(format!("{simple}["));
        for (i, c) in components.iter().enumerate() {
            let sep = if i == 0 { "" } else { ", " };
            text = concat(text, Expr::Str(format!("{sep}{}=", c.name)));
            text = concat(
                text,
                Expr::Field {
                    recv: Box::new(Expr::This),
                    name: c.name.clone(),
                },
            );
        }
        text = concat(text, Expr::Str("]".to_string()));
        methods.push(Method {
            ret_targs: Vec::new(),
            ret_super_slots: Vec::new(),
            ret_wildcard: false,
            name: "toString".to_string(),
            owner: name.to_string(),
            params: Vec::new(),
            ret: "String".to_string(),
            body: vec![Stmt::new(line, StmtKind::Return(Some(text)))],
            is_abstract: false,
            access: Access::Public,
            line,
        });
    }
    // `hashCode()` — the `31 * h + componentHash` fold, seeded at 0.
    //
    // The JLS leaves a record's hash *unspecified* beyond "derived from the
    // components", so this reproduces what openjdk 26.0.2's `ObjectMethods`
    // bootstrap computes rather than inventing one: a program that prints a
    // record's hash, or that depends on two records landing in the same
    // `HashMap` bucket, would otherwise disagree with the reference for no
    // reason a user could see.
    if !methods
        .iter()
        .any(|m| m.name == "hashCode" && m.params.is_empty())
    {
        let acc = "#h";
        let mut body = vec![Stmt::new(
            line,
            StmtKind::Local {
                targs: Vec::new(),
                wildcard: false,
                super_slots: Vec::new(),
                ty: "int".to_string(),
                name: acc.to_string(),
                init: Some(Expr::Int(0)),
                is_final: false,
            },
        )];
        for c in components {
            let mine = Expr::Field {
                recv: Box::new(Expr::This),
                name: c.name.clone(),
            };
            body.push(Stmt::new(
                line,
                StmtKind::Assign {
                    name: acc.to_string(),
                    op: AssignOp::Assign,
                    value: Expr::Binary {
                        op: BinOp::Add,
                        lhs: Box::new(Expr::Binary {
                            op: BinOp::Mul,
                            lhs: Box::new(Expr::Int(31)),
                            rhs: Box::new(Expr::Var(acc.to_string())),
                        }),
                        rhs: Box::new(component_hash(&c.ty, mine, line)),
                    },
                },
            ));
        }
        body.push(Stmt::new(
            line,
            StmtKind::Return(Some(Expr::Var(acc.to_string()))),
        ));
        methods.push(Method {
            ret_targs: Vec::new(),
            ret_super_slots: Vec::new(),
            ret_wildcard: false,
            name: "hashCode".to_string(),
            owner: name.to_string(),
            params: Vec::new(),
            ret: "int".to_string(),
            body,
            is_abstract: false,
            access: Access::Public,
            line,
        });
    }
    // `equals(Object)` — component-wise, guarded by the type test.
    if !methods
        .iter()
        .any(|m| m.name == "equals" && m.params.len() == 1)
    {
        let other = "#other";
        let mut cond = Expr::Bool(true);
        for c in components {
            let mine = Expr::Field {
                recv: Box::new(Expr::This),
                name: c.name.clone(),
            };
            let theirs = Expr::Field {
                recv: Box::new(Expr::Var(other.to_string())),
                name: c.name.clone(),
            };
            cond = Expr::Binary {
                op: BinOp::And,
                lhs: Box::new(cond),
                rhs: Box::new(component_eq(&c.ty, mine, theirs, line)),
            };
        }
        methods.push(Method {
            ret_targs: Vec::new(),
            ret_super_slots: Vec::new(),
            ret_wildcard: false,
            name: "equals".to_string(),
            owner: name.to_string(),
            params: vec![Param {
                targs: Vec::new(),
                super_slots: Vec::new(),
                wildcard: false,
                ty: "Object".to_string(),
                name: other.to_string(),
                varargs: false,
                is_final: false,
            }],
            ret: "boolean".to_string(),
            body: vec![
                Stmt::new(
                    line,
                    StmtKind::If {
                        cond: Expr::Unary {
                            op: UnOp::Not,
                            rhs: Box::new(Expr::InstanceOf {
                                expr: Box::new(Expr::Var(other.to_string())),
                                class: name.to_string(),
                                binding: None,
                                components: Vec::new(),
                            }),
                        },
                        then: vec![Stmt::new(line, StmtKind::Return(Some(Expr::Bool(false))))],
                        els: Vec::new(),
                    },
                ),
                Stmt::new(line, StmtKind::Return(Some(cond))),
            ],
            is_abstract: false,
            access: Access::Public,
            line,
        });
    }
}

/// `lhs + rhs` — the string-concatenation node the synthesized `toString`
/// bodies are built from.
fn concat(lhs: Expr, rhs: Expr) -> Expr {
    Expr::Binary {
        op: BinOp::Add,
        lhs: Box::new(lhs),
        rhs: Box::new(rhs),
    }
}

/// Split a `static` field declaration into its storage (one cell per field,
/// seeded with the type's default) and its initialization (an assignment run at
/// class-init time, in textual order with the `static { … }` blocks).
fn static_declaration(decls: Vec<FieldDecl>, fields: &mut Vec<FieldDecl>, init: &mut Vec<Stmt>) {
    for f in decls {
        let init_pos = init.len();
        if let Some(value) = f.init.clone() {
            init.push(Stmt::new(
                f.line,
                StmtKind::Assign {
                    name: f.name.clone(),
                    op: AssignOp::Assign,
                    value,
                },
            ));
        }
        fields.push(FieldDecl {
            init: None,
            init_pos,
            ..f
        });
    }
}

/// Split an instance field declaration into its storage (the field, seeded with
/// the type's default) and its initialization (a `this.f = …` assignment run in
/// textual order with the bare `{ … }` instance-initializer blocks). The mirror
/// of [`static_declaration`], one level down: an instance initializer needs a
/// bound `this`, which only the per-instance initialization subroutine has.
fn instance_declaration(decls: Vec<FieldDecl>, fields: &mut Vec<FieldDecl>, init: &mut Vec<Stmt>) {
    for f in decls {
        let init_pos = init.len();
        if let Some(value) = f.init.clone() {
            init.push(Stmt::new(
                f.line,
                StmtKind::FieldAssign {
                    recv: Expr::This,
                    name: f.name.clone(),
                    op: AssignOp::Assign,
                    value,
                },
            ));
        }
        fields.push(FieldDecl {
            init: None,
            init_pos,
            ..f
        });
    }
}

/// Give an `enum` its synthesized state and accessors, after its own members
/// have been parsed so a user-declared `toString()`/`name()`/`ordinal()` is left
/// alone. Called once per enum declaration.
fn enum_members(line: u32, owner: &str, fields: &mut Vec<FieldDecl>, methods: &mut Vec<Method>) {
    fields.push(FieldDecl {
        targs: Vec::new(),
        super_slots: Vec::new(),
        wildcard: false,
        ty: "String".to_string(),
        name: ENUM_NAME.to_string(),
        init: None,
        is_final: false,
        line,
        has_init: false,
        init_pos: 0,
    });
    fields.push(FieldDecl {
        targs: Vec::new(),
        super_slots: Vec::new(),
        wildcard: false,
        ty: "int".to_string(),
        name: ENUM_ORDINAL.to_string(),
        init: None,
        is_final: false,
        line,
        has_init: false,
        init_pos: 0,
    });
    let reader = |method: &str, field: &str, ret: &str| Method {
        ret_targs: Vec::new(),
        ret_super_slots: Vec::new(),
        ret_wildcard: false,
        name: method.to_string(),
        owner: owner.to_string(),
        params: Vec::new(),
        ret: ret.to_string(),
        body: vec![Stmt::new(
            line,
            StmtKind::Return(Some(Expr::Field {
                recv: Box::new(Expr::This),
                name: field.to_string(),
            })),
        )],
        is_abstract: false,
        access: Access::Public,
        line,
    };
    // `Enum.toString()` returns `name()`. A body that declares any of these
    // itself keeps its own version — the synthesized one is only a default.
    for (method, field, ret) in [
        ("name", ENUM_NAME, "String"),
        ("ordinal", ENUM_ORDINAL, "int"),
        ("toString", ENUM_NAME, "String"),
    ] {
        if !methods
            .iter()
            .any(|m| m.name == method && m.params.is_empty())
        {
            methods.push(reader(method, field, ret));
        }
    }
    // `Enum.getDeclaringClass()` is the enum's own class even for a constant
    // with a body, whose runtime class is the anonymous subclass.
    if !methods
        .iter()
        .any(|m| m.name == "getDeclaringClass" && m.params.is_empty())
    {
        methods.push(Method {
            ret_targs: Vec::new(),
            ret_super_slots: Vec::new(),
            ret_wildcard: false,
            name: "getDeclaringClass".to_string(),
            owner: owner.to_string(),
            params: Vec::new(),
            ret: "Class".to_string(),
            body: vec![Stmt::new(
                line,
                StmtKind::Return(Some(Expr::ClassLit(owner.to_string()))),
            )],
            is_abstract: false,
            access: Access::Public,
            line,
        });
    }
    // `Enum.compareTo` is the difference of the two ordinals — declaration
    // order — and is `final` in Java, so an enum never supplies its own. That
    // makes every enum a `Comparable`, which is what lets `Collections.sort` of
    // an enum list and a bare `a.compareTo(b)` between constants both work.
    if !methods
        .iter()
        .any(|m| m.name == "compareTo" && m.params.len() == 1)
    {
        methods.push(Method {
            ret_targs: Vec::new(),
            ret_super_slots: Vec::new(),
            ret_wildcard: false,
            name: "compareTo".to_string(),
            owner: owner.to_string(),
            params: vec![Param {
                targs: Vec::new(),
                super_slots: Vec::new(),
                wildcard: false,
                ty: owner.to_string(),
                name: "other".to_string(),
                varargs: false,
                is_final: false,
            }],
            ret: "int".to_string(),
            body: vec![Stmt::new(
                line,
                StmtKind::Return(Some(Expr::Binary {
                    op: BinOp::Sub,
                    lhs: Box::new(Expr::Field {
                        recv: Box::new(Expr::This),
                        name: ENUM_ORDINAL.to_string(),
                    }),
                    rhs: Box::new(Expr::Field {
                        recv: Box::new(Expr::Var("other".to_string())),
                        name: ENUM_ORDINAL.to_string(),
                    }),
                })),
            )],
            is_abstract: false,
            access: Access::Public,
            line,
        });
    }
    // `Enum.equals` is identity — constants are singletons, so `==` is exactly
    // it, and `final` in Java (never overridden).
    if !methods
        .iter()
        .any(|m| m.name == "equals" && m.params.len() == 1)
    {
        methods.push(Method {
            ret_targs: Vec::new(),
            ret_super_slots: Vec::new(),
            ret_wildcard: false,
            name: "equals".to_string(),
            owner: owner.to_string(),
            params: vec![Param {
                targs: Vec::new(),
                super_slots: Vec::new(),
                wildcard: false,
                ty: "Object".to_string(),
                name: "other".to_string(),
                varargs: false,
                is_final: false,
            }],
            ret: "boolean".to_string(),
            body: vec![Stmt::new(
                line,
                StmtKind::Return(Some(Expr::Binary {
                    op: BinOp::Eq,
                    lhs: Box::new(Expr::This),
                    rhs: Box::new(Expr::Var("other".to_string())),
                })),
            )],
            is_abstract: false,
            access: Access::Public,
            line,
        });
    }
}

impl Parser {
    /// Skip a generic type-parameter/argument group `< ... >` when the cursor is
    /// on `<`, matching nested `<`/`>` (Java erases these at runtime, so javars
    /// parses and discards them). A no-op when the cursor is not on `<`.
    /// Parse a *declaration's* `<…>` and record the parameter names it binds,
    /// where [`Parser::skip_generics`] parses a *use's* type arguments and keeps
    /// nothing. Returns how many names were pushed, for the caller to pop once
    /// the declaration's body is parsed.
    ///
    /// The names are the identifiers at nesting depth 1 that open the list or
    /// follow a top-level comma — `<T>`, `<K, V>`, `<T extends Comparable<T>>`.
    fn declare_generics(&mut self) -> usize {
        if !self.is(&Tok::Lt) {
            return 0;
        }
        let start = self.pos;
        self.skip_generics();
        let mut names = Vec::new();
        let mut depth = 0i32;
        let mut expect_name = false;
        for t in &self.toks[start..self.pos] {
            match &t.kind {
                Tok::Lt => {
                    depth += 1;
                    expect_name = depth == 1;
                }
                k if k.generic_closers() > 0 => {
                    depth -= k.generic_closers();
                    expect_name = false;
                }
                Tok::Comma if depth == 1 => expect_name = true,
                Tok::Ident(w) if expect_name && depth == 1 => {
                    names.push(w.clone());
                    expect_name = false;
                }
                _ => expect_name = false,
            }
        }
        let n = names.len();
        self.type_params.extend(names);
        n
    }

    /// Drop the `n` most recently declared type-parameter names.
    fn undeclare_generics(&mut self, n: usize) {
        self.type_params.truncate(self.type_params.len() - n);
    }

    /// Parse a *use's* type-argument group `<…>` (as [`Parser::skip_generics`]
    /// does) and answer its top-level arguments in
    /// [`crate::ast::generic_parts`] form. A name bound as a type parameter
    /// erases to `Object`, the erasure `javac` gives it; an annotation on an
    /// argument is dropped. Empty when the cursor is not on `<`.
    fn type_args(&mut self) -> Vec<String> {
        if !self.is(&Tok::Lt) {
            self.last_targs_wildcard = false;
            self.last_super_slots.clear();
            return Vec::new();
        }
        let start = self.pos;
        self.skip_generics();
        let mut text = String::new();
        let mut toks = self.toks[start..self.pos].iter().peekable();
        while let Some(t) = toks.next() {
            match &t.kind {
                Tok::At => {
                    toks.next();
                }
                Tok::Ident(w) => {
                    if text.ends_with(|c: char| c.is_alphanumeric() || c == '_' || c == '?') {
                        text.push(' ');
                    }
                    // A type variable is kept as `#T`, which a use site
                    // substitutes from its receiver's type arguments and
                    // otherwise reads as its erasure, `Object`.
                    if self.type_params.contains(w) && !text.ends_with('.') {
                        text.push('#');
                    }
                    text.push_str(w);
                }
                Tok::Lt => text.push('<'),
                Tok::Comma => text.push(','),
                Tok::Question => text.push('?'),
                Tok::Dot => text.push('.'),
                Tok::LBracket => text.push('['),
                Tok::RBracket => text.push(']'),
                k => {
                    for _ in 0..k.generic_closers() {
                        text.push('>');
                    }
                }
            }
        }
        let (_, args) = crate::ast::generic_parts(&format!("T{text}"));
        self.last_targs_wildcard = args.iter().any(|a| a.trim_start().starts_with('?'));
        self.last_super_slots = (0..args.len())
            .filter(|&i| {
                args[i]
                    .trim_start()
                    .strip_prefix('?')
                    .is_some_and(|r| r.trim_start().starts_with("super"))
            })
            .collect();
        args.iter()
            .map(|a| crate::ast::normalize_type_arg(a))
            .collect()
    }

    fn skip_generics(&mut self) {
        if !self.is(&Tok::Lt) {
            return;
        }
        let mut depth = 0;
        loop {
            match self.peek() {
                Tok::Lt => depth += 1,
                // A nested type argument closes with `>>`/`>>>`, which the lexer
                // takes as one shift token — so a closer is worth however many
                // `>` it spells.
                t if t.generic_closers() > 0 => {
                    depth -= t.generic_closers();
                    if depth <= 0 {
                        self.advance();
                        return;
                    }
                }
                Tok::Eof => return,
                _ => {}
            }
            self.advance();
        }
    }

    /// True when the member at the cursor is a (possibly modifier-prefixed)
    /// nested `class`, `interface`, `enum`, or `record` declaration.
    ///
    /// The modifier scan is [`class_modifier_len`]'s, so a `sealed` nested type
    /// is recognised here exactly as at the top level.
    fn at_nested_class(&self) -> bool {
        let mut j = self.pos;
        loop {
            let n = class_modifier_len(&self.toks, j);
            if n == 0 {
                break;
            }
            j += n;
        }
        matches!(self.toks[j].kind, Tok::Class)
            || matches!(&self.toks[j].kind, Tok::Ident(w) if w == "interface" || w == "enum")
            || record_at(&self.toks, j)
    }

    /// True when the cursor is on a `class` declaration whose modifiers do not
    /// include `static`.
    fn at_inner_class(&self) -> bool {
        let mut j = self.pos;
        loop {
            let n = class_modifier_len(&self.toks, j);
            if n == 0 {
                break;
            }
            if matches!(self.toks[j].kind, Tok::Static) {
                return false;
            }
            j += n;
        }
        matches!(self.toks[j].kind, Tok::Class)
    }

    /// Parse a local type declaration and hoist it (see `statement_kind`).
    fn local_type_decl(&mut self) -> Result<String, String> {
        let mut j = self.pos;
        loop {
            let n = class_modifier_len(&self.toks, j);
            if n == 0 {
                break;
            }
            // JLS 14.3: a local class or interface takes no access modifier and
            // no `static` (a local record, enum or interface is implicitly
            // static), and JLS 8.1.1.2 forbids `sealed`/`non-sealed` on one.
            let word = match &self.toks[j].kind {
                Tok::Public => Some("public"),
                Tok::Static => Some("static"),
                Tok::Ident(w) if n == 3 => (w == "non").then_some("non-sealed"),
                Tok::Ident(w) => ["private", "protected", "sealed"]
                    .into_iter()
                    .find(|m| m == w),
                _ => None,
            };
            if let Some(m) = word {
                return Err(format!(
                    "javars: modifier `{m}` not allowed on a local class or interface (line {})",
                    self.toks[j].line
                ));
            }
            j += n;
        }
        let name = match &self.toks[j + 1].kind {
            Tok::Ident(n) => n.clone(),
            other => return Err(format!("javars: expected a type name but found {other}")),
        };
        let outer = self.enclosing.last().cloned().unwrap_or_default();
        let top = outer.split('$').next().unwrap_or_default().to_string();
        let n = self.local_counts.entry((top, name.clone())).or_insert(0);
        *n += 1;
        let binary = format!("{outer}${n}{name}");
        // javars resolves types in one flat namespace, so the local type is
        // declared under its binary name and every mention of the simple name
        // from the declaration to the end of the enclosing block -- its scope,
        // JLS 6.3 -- is renamed to match. Two methods may then each declare a
        // local `P` (`T$1P`, `T$2P`), and a local type may shadow a member or
        // top-level type of the same name. A name after `.` is a member
        // selection, never the local type, so it is left alone.
        let end = block_end(&self.toks, self.pos);
        for k in self.pos..end {
            let after_dot = k > 0 && matches!(self.toks[k - 1].kind, Tok::Dot);
            if !after_dot && matches!(&self.toks[k].kind, Tok::Ident(w) if *w == name) {
                self.toks[k].kind = Tok::Ident(binary.clone());
            }
        }
        self.local_binary = Some(binary);
        let (mut entry, mut methods, mut classes) = (None, Vec::new(), Vec::new());
        let start = self.pos;
        // A local class in an instance context is inner (JLS 8.1.3): it holds
        // the instance of the class whose method declares it.
        if !self.in_static && self.at_inner_class() {
            self.inner_of = self.enclosing_names.last().cloned();
        }
        self.parse_class(None, &mut entry, &mut methods, &mut classes)?;
        // `parse_class` pushes the declaration itself after any member types.
        if let Some(cl) = classes.last_mut() {
            self.capture_locals(cl, start);
        }
        let declared = classes.last().map(|cl| cl.name.clone()).unwrap_or_default();
        self.local_methods.append(&mut methods);
        self.local_classes.append(&mut classes);
        Ok(declared)
    }

    /// Give a local class the enclosing locals its body reads (JLS 8.1.3).
    ///
    /// javac's lowering, which javars follows: each captured local becomes a
    /// field of the class and a trailing parameter of every constructor, and
    /// every `new`, `this(…)`, and `super(…)` naming the class passes the
    /// value along (`Compiler::with_captures`). The name the body reads then
    /// resolves to that field. Java requires a captured local to be
    /// effectively final, so the copy taken at construction is the value.
    ///
    /// A local is captured when its name appears in the class's tokens other
    /// than as a member selection (`x.name`) or a call (`name(…)`), and the
    /// class declares no field of that name — a field shadows the local. A
    /// superclass that is itself a capturing local class passes its captures
    /// down. Records, enums, and interfaces are implicitly `static` and never
    /// capture.
    fn capture_locals(&mut self, cl: &mut Class, start: usize) {
        if cl.is_record || cl.is_enum || cl.is_interface {
            return;
        }
        let mut read = std::collections::HashSet::new();
        for k in start..self.pos {
            if let Tok::Ident(w) = &self.toks[k].kind {
                let after_dot = matches!(self.toks[k - 1].kind, Tok::Dot);
                let called = matches!(self.toks[k + 1].kind, Tok::LParen);
                if !after_dot && !called {
                    read.insert(w.as_str());
                }
            }
        }
        // An inner local class already holds its enclosing instance.
        let held = |caps: &[Param], name: &str| caps.iter().any(|c| c.name == name);
        let inherited: Vec<Param> = cl
            .superclass
            .as_ref()
            .and_then(|s| self.local_captures.get(s))
            .into_iter()
            .flatten()
            .filter(|c| !held(&cl.captures, &c.name))
            .cloned()
            .collect();
        let mut captures = inherited.clone();
        for (i, (name, ty)) in self.scope.iter().enumerate() {
            let shadowed = self.scope[i + 1..].iter().any(|(n, _)| n == name);
            if shadowed
                || !read.contains(name.as_str())
                || cl.fields.iter().any(|f| f.name == *name)
                || held(&captures, name)
                || held(&cl.captures, name)
            {
                continue;
            }
            captures.push(Param {
                targs: Vec::new(),
                super_slots: Vec::new(),
                wildcard: false,
                ty: ty.clone(),
                name: name.clone(),
                varargs: false,
                is_final: false,
            });
        }
        if !captures.is_empty() {
            attach_captures(cl, captures, inherited.len());
        }
        if !cl.captures.is_empty() {
            self.local_captures
                .insert(cl.name.clone(), cl.captures.clone());
        }
    }

    /// True when the cursor is on a `record Name(` header. `record` is a
    /// contextual keyword in Java, so the shape — not the word alone — is what
    /// makes it one; a variable or method named `record` still parses.
    fn at_record(&self) -> bool {
        record_at(&self.toks, self.pos)
    }

    /// A record's *compact* constructor — `Point { … }`, no parameter list. Its
    /// body validates/normalizes the components; the field assignments Java
    /// appends afterwards are supplied by [`record_members`], so the canonical
    /// constructor synthesized here already carries the component parameters.
    fn try_compact_ctor(
        &mut self,
        class_name: &str,
        is_record: bool,
        components: &[Param],
    ) -> Result<Option<Ctor>, String> {
        if !is_record
            || !(matches!(self.peek(), Tok::Ident(n) if n == class_name)
                && matches!(self.toks[self.pos + 1].kind, Tok::LBrace))
        {
            return Ok(None);
        }
        let line = self.line();
        self.advance(); // class name
        self.advance(); // {
        let body = self.block()?;
        Ok(Some(Ctor {
            params: components.to_vec(),
            body,
            line,
            end_line: self.toks[self.pos - 1].line,
            implicit: false,
        }))
    }

    /// If the cursor is at a constructor (`[public] Name(<params>) { ... }` where
    /// `Name` is the enclosing class), parse it; otherwise restore and return
    /// `None`. A constructor has no return type — the class name sits directly
    /// before the `(`.
    fn try_ctor(&mut self, class_name: &str) -> Result<Option<Ctor>, String> {
        let save = self.pos;
        while matches!(self.peek(), Tok::Public | Tok::Static)
            || matches!(self.peek(), Tok::Ident(w) if w == "final" || w == "abstract" || w == "private" || w == "protected")
        {
            self.advance();
        }
        // A generic constructor (`<T> Main(T t)`, JLS 8.8.4) binds its own
        // type parameters for the signature and body.
        let generics = self.declare_generics();
        let line = self.line();
        let is_ctor = matches!(self.peek(), Tok::Ident(n) if n == class_name)
            && matches!(&self.toks[self.pos + 1].kind, Tok::LParen);
        if !is_ctor {
            self.pos = save;
            self.undeclare_generics(generics);
            return Ok(None);
        }
        self.advance(); // class name
        self.eat(&Tok::LParen)?;
        let params = self.params()?;
        self.eat(&Tok::RParen)?;
        self.skip_throws()?;
        self.eat(&Tok::LBrace)?;
        let body = self.body_with_params(&params, false)?;
        self.undeclare_generics(generics);
        Ok(Some(Ctor {
            params,
            body,
            line,
            end_line: self.toks[self.pos - 1].line,
            implicit: false,
        }))
    }

    /// Parse one or more field declarations sharing a type (`int x, y = 3;`).
    /// Restores and returns `None` if the member is not a field (e.g. a method
    /// the earlier probes already rejected — a `type name (` shape). The `bool`
    /// of the result reports whether the declaration carried `static`: a
    /// `static` field is one shared cell per class and an instance field is one
    /// per object, so the caller routes them to different sinks.
    fn try_fields(&mut self) -> Result<Option<(Vec<FieldDecl>, bool)>, String> {
        let save = self.pos;
        let mut saw_static = false;
        let mut saw_final = false;
        while matches!(self.peek(), Tok::Public | Tok::Static)
            || matches!(self.peek(), Tok::Ident(w) if w == "final" || w == "private" || w == "protected" || w == "volatile" || w == "transient")
        {
            if matches!(self.peek(), Tok::Static) {
                saw_static = true;
            }
            if matches!(self.peek(), Tok::Ident(w) if w == "final") {
                saw_final = true;
            }
            self.advance();
        }
        if !self.at_type() {
            self.pos = save;
            return Ok(None);
        }
        let base_ty = self.type_name()?;
        let targs = self.last_targs.clone();
        let super_slots = self.last_super_slots.clone();
        let wildcard = self.last_targs_wildcard;
        // A field is `type name` where name is not followed by `(` (that would be
        // a method the method-probe should have taken).
        let first_is_field = matches!(self.peek(), Tok::Ident(_))
            && !matches!(&self.toks[self.pos + 1].kind, Tok::LParen);
        if !first_is_field {
            self.pos = save;
            return Ok(None);
        }
        let mut out = Vec::new();
        loop {
            // Each declarator in `int a = 1, b = 2;` reports its own line, so a
            // duplicate is pointed at where it was written.
            let line = self.line();
            let (name, ty) = self.declarator(&base_ty)?;
            let init = if self.is(&Tok::Assign) {
                self.advance();
                Some(self.var_init()?)
            } else {
                None
            };
            out.push(FieldDecl {
                ty,
                targs: targs.clone(),
                super_slots: super_slots.clone(),
                wildcard,
                name,
                has_init: init.is_some(),
                init,
                is_final: saw_final,
                line,
                init_pos: 0,
            });
            if self.is(&Tok::Comma) {
                self.advance();
            } else {
                break;
            }
        }
        self.eat(&Tok::Semi)?;
        Ok(Some((out, saw_static)))
    }

    /// If the cursor is at a method (`[modifiers] <ret> name(<params>) { ... }`),
    /// parse it and report whether it was `static`. Otherwise restore the cursor
    /// and return `None` (fields and constructors are handled by their own
    /// probes). `main` is matched earlier by [`Parser::try_main`], so it never
    /// reaches here.
    fn try_any_method(&mut self, owner: &str) -> Result<Option<(Method, bool)>, String> {
        let save = self.pos;
        let mut saw_static = false;
        let mut saw_synchronized = false;
        let mut access = Access::Package;
        // Modifiers, including interface method modifiers (`default`, `abstract`)
        // and access/other qualifiers, in any order.
        while matches!(self.peek(), Tok::Public | Tok::Static | Tok::Default)
            || matches!(self.peek(), Tok::Ident(w) if w == "final" || w == "abstract" || w == "private" || w == "protected" || w == "synchronized" || w == "native")
        {
            match self.peek() {
                Tok::Static => saw_static = true,
                Tok::Public => access = Access::Public,
                Tok::Ident(w) if w == "private" => access = Access::Private,
                Tok::Ident(w) if w == "protected" => access = Access::Protected,
                Tok::Ident(w) if w == "synchronized" => saw_synchronized = true,
                _ => {}
            }
            self.advance();
        }
        // Optional generic method type parameters `<T> T id(T x)` — erased, with
        // the names kept in scope for the signature and body.
        let method_generics = self.declare_generics();
        // A return type is required, so peeking a non-type here means this is not
        // a method (it is a field or constructor).
        if !self.at_type() {
            self.pos = save;
            self.undeclare_generics(method_generics);
            return Ok(None);
        }
        let line = self.line();
        let ret = self.type_name()?;
        let ret_targs = self.last_targs.clone();
        let ret_super_slots = self.last_super_slots.clone();
        let ret_wildcard = self.last_targs_wildcard;
        // `<ret> name (` — anything else (e.g. `int COUNT =`) is a field.
        let name = match self.peek().clone() {
            Tok::Ident(n) if matches!(&self.toks[self.pos + 1].kind, Tok::LParen) => {
                self.advance();
                n
            }
            _ => {
                self.pos = save;
                self.undeclare_generics(method_generics);
                return Ok(None);
            }
        };
        self.eat(&Tok::LParen)?;
        let params = self.params()?;
        self.eat(&Tok::RParen)?;
        self.skip_throws()?;
        // An interface abstract method (or `abstract` class method) ends in `;`
        // with no body; a concrete/`default` method has a `{ ... }` block.
        let (body, is_abstract) = if self.is(&Tok::Semi) {
            self.advance();
            (Vec::new(), true)
        } else {
            self.eat(&Tok::LBrace)?;
            let body = self.body_with_params(&params, saw_static)?;
            // A `synchronized` method holds `this`'s monitor, or the class's
            // when it is static, for as long as it runs (JLS 8.4.3.6).
            let body = if saw_synchronized && self.threads {
                let monitor = match saw_static {
                    true => Expr::ClassLit(owner.to_string()),
                    false => Expr::This,
                };
                vec![Stmt::new(line, self.locked(monitor, body, line))]
            } else {
                body
            };
            (body, false)
        };
        self.undeclare_generics(method_generics);
        Ok(Some((
            Method {
                name,
                owner: owner.to_string(),
                params,
                ret,
                ret_targs,
                ret_super_slots,
                ret_wildcard,
                body,
                is_abstract,
                access,
                line,
            },
            saw_static,
        )))
    }

    /// Skip a `throws A, B` clause following a method/constructor parameter
    /// list. javars has no checked-exception analysis — an exception either
    /// reaches a handler or terminates the program — so the declared list is
    /// parsed and discarded, exactly as its runtime effect is nil.
    fn skip_throws(&mut self) -> Result<(), String> {
        if !matches!(self.peek(), Tok::Ident(w) if w == "throws") {
            return Ok(());
        }
        self.advance();
        loop {
            self.type_name()?;
            if self.is(&Tok::Comma) {
                self.advance();
            } else {
                return Ok(());
            }
        }
    }

    /// Parse a comma-separated formal parameter list `<type> <name>, ...`, the
    /// cursor sitting just past the opening `(`. Stops at the closing `)`.
    fn params(&mut self) -> Result<Vec<Param>, String> {
        let mut out = Vec::new();
        if self.is(&Tok::RParen) {
            return Ok(out);
        }
        loop {
            // `final` on a formal parameter only forbids assigning it.
            let is_final = matches!(self.peek(), Tok::Ident(w) if w == "final");
            if is_final {
                self.advance();
            }
            let mut ty = self.type_name()?;
            let targs = self.last_targs.clone();
            let super_slots = self.last_super_slots.clone();
            let wildcard = self.last_targs_wildcard;
            // A varargs parameter (`String... args`) *is* an array parameter —
            // inside the body it is a `String[]`. The dots additionally admit
            // Java's third resolution phase, so the flag rides along on the
            // parameter for the compiler's call-site packing.
            let mut varargs = false;
            if self.is(&Tok::Dot) && matches!(self.toks[self.pos + 1].kind, Tok::Dot) {
                self.advance();
                self.advance();
                self.eat(&Tok::Dot)?;
                ty.push_str("[]");
                varargs = true;
            }
            let (name, ty) = self.declarator(&ty)?;
            // A varargs parameter is an array, whose members see no type
            // arguments.
            let targs = if varargs { Vec::new() } else { targs };
            out.push(Param {
                ty,
                targs,
                super_slots: if varargs { Vec::new() } else { super_slots },
                wildcard: wildcard && !varargs,
                name,
                varargs,
                is_final,
            });
            if self.is(&Tok::Comma) {
                self.advance();
            } else {
                break;
            }
        }
        Ok(out)
    }

    /// True when the cursor sits on a type name (`void` or an identifier,
    /// possibly followed by `[]`).
    fn at_type(&self) -> bool {
        matches!(self.peek(), Tok::Void | Tok::Ident(_))
    }

    /// Read a type's name, dropping any package qualifier
    /// (`java.util.List` → `List`). javars keys every type on its simple name —
    /// there is no JDK to import from and no package graph — so the prefix
    /// carries no meaning, exactly as it does not for the qualified *static*
    /// call `java.util.Arrays.sort(x)`.
    ///
    /// A segment counts as a package only when it starts with a lowercase letter
    /// *and* is followed by another name. That is what keeps `Map.Entry` (a
    /// nested type, not a package) and the expression `obj.field` out of the
    /// loop, and what leaves `int... xs` alone (the dot is not followed by a
    /// name).
    fn simple_type_name(&mut self) -> Result<String, String> {
        let mut ty = self.ident()?;
        // Two kinds of qualifier lead to a type name, and they are told apart by
        // which segment is capitalised:
        //
        //   `java.util.List xs`  — a *package* qualifier, lowercase segments
        //   `T.Point p`          — an *enclosing class*, so the next segment is
        //                          itself a type name and starts uppercase
        //
        // Only the last segment is kept either way: javars flattens a nested
        // class to its simple name, which is the name `new Point(…)` already
        // uses inside the same file. Requiring the *next* segment to be
        // capitalised is what keeps `System.out.println(x)` an expression —
        // `out` is a field, not a nested type.
        while self.is(&Tok::Dot)
            && matches!(&self.toks[self.pos + 1].kind,
                Tok::Ident(n) if ty.starts_with(|c: char| c.is_lowercase())
                    || n.starts_with(|c: char| c.is_uppercase()))
        {
            self.advance();
            let outer = std::mem::replace(&mut ty, self.ident()?);
            if let Some(d) = crate::jdklib::qualified(&outer, &ty) {
                ty = d.to_string();
            }
        }
        Ok(ty)
    }

    /// Parse one declarator — its name plus any C-style array suffix — and
    /// return `(name, type)`. Java lets the brackets sit after the *name*
    /// (`int a[]`) as well as after the type (`int[] a`), and the two spellings
    /// declare the same thing; the difference only shows in a multi-declarator
    /// statement, where a suffix binds to its own declarator alone, so
    /// `int a[], b;` declares an `int[]` and an `int`.
    fn declarator(&mut self, base_ty: &str) -> Result<(String, String), String> {
        let name = self.ident()?;
        let mut ty = base_ty.to_string();
        while self.is(&Tok::LBracket) && matches!(self.toks[self.pos + 1].kind, Tok::RBracket) {
            self.advance();
            self.advance();
            ty.push_str("[]");
        }
        Ok((name, ty))
    }

    /// Parse a declaration-position type: `void`, `int`, `String`, `int[]`, ….
    /// Trailing `[]` pairs are folded into the returned name (e.g. `int[]`).
    fn type_name(&mut self) -> Result<String, String> {
        let mut ty = self.simple_type_name()?;
        // A name bound as a type parameter erases to `Object`, not to itself —
        // see [`Parser::type_params`]. Its one "type argument" is the variable
        // itself, `#T`, which is how a declaration records that its type is
        // one (see [`crate::ast::StmtKind::Local::targs`]).
        let tvar = self.type_params.contains(&ty).then(|| format!("#{ty}"));
        if tvar.is_some() {
            ty = "Object".to_string();
        }
        // Naming a functional interface pulls in the prelude that declares it,
        // even when the program never writes a lambda literal (a method
        // parameter of type `Runnable` is enough).
        if crate::prelude::is_functional(&ty) {
            self.uses_functional = true;
        }
        // Generic type arguments (`List<String>`, `Map<K, V>`) are erased from
        // the type itself, but kept beside it for a declaration to record. An
        // array of a generic type keeps none: its own members never see them.
        self.last_targs = self.type_args();
        if let Some(t) = tvar {
            self.last_targs = vec![t];
        }
        while self.is(&Tok::LBracket) {
            self.advance();
            self.eat(&Tok::RBracket)?;
            ty.push_str("[]");
            self.last_targs.clear();
        }
        Ok(ty)
    }

    /// If the cursor is at `public static void main(String[] args)`, parse its
    /// body and the name it gives its parameter. Otherwise leave the cursor
    /// untouched and return None. The enclosing class name is the caller's, so
    /// the returned [`Entry`] carries an empty one for it to fill in.
    fn try_main(&mut self) -> Result<Option<Entry>, String> {
        let save = self.pos;
        // modifiers in any order
        let mut saw_static = false;
        while matches!(self.peek(), Tok::Public | Tok::Static) {
            if matches!(self.peek(), Tok::Static) {
                saw_static = true;
            }
            self.advance();
        }
        let is_void = self.is(&Tok::Void);
        let named_main = matches!(self.peek(), Tok::Void)
            && matches!(&self.toks[self.pos + 1].kind, Tok::Ident(n) if n == "main");
        if !(saw_static && is_void && named_main) {
            self.pos = save;
            return Ok(None);
        }
        self.eat(&Tok::Void)?; // void
        self.ident()?; // main
        self.eat(&Tok::LParen)?;
        // `main` takes `String[] args` (or `String... args`, or nothing). The
        // name is what the compiler binds the real program arguments to.
        let params = self.params()?;
        self.eat(&Tok::RParen)?;
        self.skip_throws()?;
        self.eat(&Tok::LBrace)?;
        let body = self.body_with_params(&params, true)?;
        let param = params.into_iter().next().map(|p| p.name);
        Ok(Some(Entry {
            class_name: String::new(),
            body,
            param,
        }))
    }

    /// Skip a non-`main` member by matching its braces (or a field `;`).
    fn skip_member(&mut self) -> Result<(), String> {
        while !self.is(&Tok::Eof) {
            match self.peek() {
                Tok::LBrace => {
                    let mut depth = 0;
                    loop {
                        match self.advance() {
                            Tok::LBrace => depth += 1,
                            Tok::RBrace => {
                                depth -= 1;
                                if depth == 0 {
                                    return Ok(());
                                }
                            }
                            Tok::Eof => return Ok(()),
                            _ => {}
                        }
                    }
                }
                Tok::Semi => {
                    self.advance();
                    return Ok(());
                }
                Tok::RBrace => return Ok(()),
                _ => {
                    self.advance();
                }
            }
        }
        Ok(())
    }

    /// Parse a `{ ... }` body already past the opening brace; consumes the `}`.
    fn block(&mut self) -> Result<Vec<Stmt>, String> {
        let mark = self.scope.len();
        let mut out = Vec::new();
        while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
            out.push(self.statement()?);
        }
        self.scope.truncate(mark);
        self.eat(&Tok::RBrace)?;
        Ok(out)
    }

    /// Parse a method or constructor body (the cursor just past its `{`) with
    /// the formal parameters in [`Parser::scope`] for its duration.
    fn body_with_params(&mut self, params: &[Param], is_static: bool) -> Result<Vec<Stmt>, String> {
        let mark = self.scope.len();
        let outer_static = std::mem::replace(&mut self.in_static, is_static);
        self.scope
            .extend(params.iter().map(|p| (p.name.clone(), p.ty.clone())));
        let body = self.block();
        self.scope.truncate(mark);
        self.in_static = outer_static;
        body
    }

    /// Parse a `{ ... }` or a single statement into a statement list.
    fn braced_or_single(&mut self) -> Result<Vec<Stmt>, String> {
        if self.is(&Tok::LBrace) {
            self.advance();
            self.block()
        } else {
            Ok(vec![self.statement()?])
        }
    }

    /// Parse one statement, tagging it with the source line it starts on.
    fn statement(&mut self) -> Result<Stmt, String> {
        let line = self.line();
        // A declaration adds its names to the enclosing block; every other
        // statement's own declarations (a `for` init, a caught exception) end
        // with it.
        let mark = self.scope.len();
        let kind = self.statement_kind()?;
        if !matches!(kind, StmtKind::Local { .. } | StmtKind::Locals(_)) {
            self.scope.truncate(mark);
        }
        Ok(Stmt::new(line, kind))
    }

    fn statement_kind(&mut self) -> Result<StmtKind, String> {
        // A local `class`, `record`, `enum`, or `interface` (JLS 14.3). Records,
        // enums, and interfaces declared in a body are implicitly `static`, so
        // hoisting one to the program's type list changes nothing it can see;
        // a local class that reads an enclosing local is refused where that
        // name fails to resolve rather than capturing it. The type keeps
        // `javac`'s binary name, `Outer$1Name`.
        if self.at_nested_class() {
            let class = self.local_type_decl()?;
            return Ok(StmtKind::LocalClass(class));
        }
        // A labeled statement `label: <stmt>` — an identifier immediately
        // followed by `:`. (A ternary is never a valid statement expression, so
        // a leading `Ident :` is unambiguously a label.)
        if let Tok::Ident(label) = self.peek().clone() {
            if matches!(self.toks[self.pos + 1].kind, Tok::Colon) {
                self.advance(); // label
                self.advance(); // :
                let body = self.statement()?;
                return Ok(StmtKind::Labeled {
                    label,
                    body: Box::new(body),
                });
            }
        }
        // `try` and `throw` are not reserved tokens in this lexer (they lex as
        // identifiers, like `instanceof` and `interface`), so they are matched
        // here by name before the general statement forms.
        if let Tok::Ident(w) = self.peek() {
            match w.as_str() {
                "try" => return self.try_stmt(),
                // `yield <expr>;` is a keyword only inside an arrow-`switch`
                // arm body — Java's contextual rule, which keeps a variable or
                // method named `yield` working everywhere else.
                "yield" if self.switch_expr_depth > 0 => {
                    self.advance();
                    let e = self.expression()?;
                    self.eat(&Tok::Semi)?;
                    return Ok(StmtKind::Yield(e));
                }
                // `assert cond;` / `assert cond : detail;` (JLS 14.10). The
                // reference launcher runs with assertions disabled unless `-ea`
                // is given, and a disabled assertion evaluates *neither*
                // expression, so the statement compiles to nothing; the flow
                // pass still reads it (see [`StmtKind::Assert`]).
                "assert" => {
                    self.advance();
                    let cond = self.expression()?;
                    let detail = if self.is(&Tok::Colon) {
                        self.advance();
                        Some(self.expression()?)
                    } else {
                        None
                    };
                    self.eat(&Tok::Semi)?;
                    return Ok(StmtKind::Assert { cond, detail });
                }
                "throw" => {
                    self.uses_exceptions = true;
                    self.advance();
                    let e = self.expression()?;
                    self.eat(&Tok::Semi)?;
                    return Ok(StmtKind::Throw(e));
                }
                // `synchronized (m) { … }` — a statement here, but also a method
                // modifier, so the `(` is what tells the two apart.
                "synchronized" if matches!(self.toks[self.pos + 1].kind, Tok::LParen) => {
                    return self.synchronized_stmt()
                }
                _ => {}
            }
        }
        match self.peek() {
            Tok::If => self.if_stmt(),
            Tok::While => self.while_stmt(),
            Tok::Do => self.do_stmt(),
            Tok::For => self.for_stmt(),
            Tok::Switch => self.switch_stmt(),
            Tok::Return => {
                // `return;` or `return <expr>;`. The compiler resolves the
                // context: a value return is valid in a method but rejected in
                // `void main`.
                self.advance();
                if self.is(&Tok::Semi) {
                    self.advance();
                    Ok(StmtKind::Return(None))
                } else {
                    let e = self.expression()?;
                    self.eat(&Tok::Semi)?;
                    Ok(StmtKind::Return(Some(e)))
                }
            }
            Tok::Break => {
                self.advance();
                let label = self.optional_label();
                self.eat(&Tok::Semi)?;
                Ok(StmtKind::Break(label))
            }
            Tok::Continue => {
                self.advance();
                let label = self.optional_label();
                self.eat(&Tok::Semi)?;
                Ok(StmtKind::Continue(label))
            }
            Tok::LBrace => {
                self.advance();
                // a bare block: flatten into a single synthetic if-true. Slice 1
                // has no lexical scopes, so inlining is behavior-preserving.
                let body = self.block()?;
                Ok(StmtKind::If {
                    cond: Expr::Bool(true),
                    then: body,
                    els: vec![],
                })
            }
            _ => self.simple_statement(true),
        }
    }

    /// Local decl, assignment, or expression statement. `expect_semi` consumes
    /// the trailing `;` (false for the `for` init/update clauses).
    fn simple_statement(&mut self, expect_semi: bool) -> Result<StmtKind, String> {
        // A local declaration starts with a type keyword/ident followed by an
        // identifier: `int x`, `String s`, `var v`, `int[] a`, `Point p`.
        if self.looks_like_decl() {
            let is_final = matches!(self.peek(), Tok::Ident(w) if w == "final");
            if is_final {
                self.advance();
            }
            let base_ty = self.type_name()?;
            let targs = self.last_targs.clone();
            let wildcard = self.last_targs_wildcard;
            let super_slots = self.last_super_slots.clone();
            // Every declarator of the statement, in source order: `int a = 1,
            // b = 2;` is two, and `int a[], b;` gives them different types.
            let mut decls = Vec::new();
            loop {
                let line = self.line();
                let (name, ty) = self.declarator(&base_ty)?;
                let init = if self.is(&Tok::Assign) {
                    self.advance();
                    Some(self.var_init()?)
                } else {
                    None
                };
                self.scope.push((name.clone(), ty.clone()));
                decls.push(Stmt::new(
                    line,
                    StmtKind::Local {
                        ty,
                        targs: targs.clone(),
                        wildcard,
                        super_slots: super_slots.clone(),
                        name,
                        init,
                        is_final,
                    },
                ));
                if !self.is(&Tok::Comma) {
                    break;
                }
                self.advance();
            }
            // `var a = 1, b = 2;` is not Java: each `var` declarator would need
            // its own inferred type, so the language forbids the compound form.
            if base_ty == "var" && decls.len() > 1 {
                return Err(format!(
                    "javars: 'var' is not allowed in a compound declaration on line {}",
                    self.line()
                ));
            }
            if expect_semi {
                self.eat(&Tok::Semi)?;
            }
            // A one-declarator statement stays the plain `Local` node, so the
            // overwhelmingly common shape emits exactly the bytecode it did.
            return Ok(if decls.len() == 1 {
                decls.pop().expect("length checked").kind
            } else {
                StmtKind::Locals(decls)
            });
        }

        // Bare-variable fast paths: `x <op>= e` and `x++`/`x--`. Handled before
        // the general expression parse because `primary` rejects a bare `x++` in
        // value position (post-inc/dec is a statement, not an expression here).
        if let Tok::Ident(name) = self.peek().clone() {
            let next = &self.toks[self.pos + 1].kind;
            if let Some(op) = assign_op(next) {
                self.advance(); // name
                self.advance(); // op
                let value = self.expression()?;
                if expect_semi {
                    self.eat(&Tok::Semi)?;
                }
                return Ok(StmtKind::Assign { name, op, value });
            }
            if matches!(next, Tok::PlusPlus | Tok::MinusMinus) {
                let inc = matches!(next, Tok::PlusPlus);
                self.advance(); // name
                self.advance(); // ++/--
                if expect_semi {
                    self.eat(&Tok::Semi)?;
                }
                return Ok(StmtKind::Expr(Expr::PostIncDec { name, inc }));
            }
        }

        // Otherwise parse an lvalue/expression, then decide by what follows: an
        // `a[i] = …` / `obj.f = …` assignment, an `a[i]++` post-inc, or a plain
        // expression statement (`System.out.println(...)`, a call, `new C(...)`).
        let lhs = self.expression()?;
        // A top-level assignment is a statement, and keeps the statement
        // lowering (which leaves nothing on the stack) rather than the value
        // form's read-back.
        if let Expr::Assign {
            target, op, value, ..
        } = lhs
        {
            if expect_semi {
                self.eat(&Tok::Semi)?;
            }
            return self.make_assign(*target, op, *value);
        }
        if let Some(op) = assign_op(self.peek()) {
            self.advance();
            let value = self.expression()?;
            if expect_semi {
                self.eat(&Tok::Semi)?;
            }
            return self.make_assign(lhs, op, value);
        }
        if matches!(self.peek(), Tok::PlusPlus | Tok::MinusMinus) {
            let inc = matches!(self.peek(), Tok::PlusPlus);
            self.advance();
            if expect_semi {
                self.eat(&Tok::Semi)?;
            }
            // The discarded statement result makes `a[i]++` == `a[i] += 1`.
            let op = if inc { AssignOp::Add } else { AssignOp::Sub };
            return self.make_assign(lhs, op, Expr::Int(1));
        }
        if expect_semi {
            self.eat(&Tok::Semi)?;
        }
        Ok(StmtKind::Expr(lhs))
    }

    /// Build an assignment statement from a parsed lvalue expression, rejecting
    /// non-assignable left-hand sides.
    fn make_assign(&self, lhs: Expr, op: AssignOp, value: Expr) -> Result<StmtKind, String> {
        match lhs {
            Expr::Var(name) => Ok(StmtKind::Assign { name, op, value }),
            Expr::Index { array, index } => Ok(StmtKind::IndexAssign {
                array: *array,
                index: *index,
                op,
                value,
            }),
            Expr::Field { recv, name } => Ok(StmtKind::FieldAssign {
                recv: *recv,
                name,
                op,
                value,
            }),
            other => Err(format!(
                "javars: `{other:?}` is not an assignable target on line {}",
                self.line()
            )),
        }
    }

    /// Parse a variable/field initializer: an array literal `{...}` when the
    /// cursor is on `{`, otherwise an ordinary expression.
    fn var_init(&mut self) -> Result<Expr, String> {
        if self.is(&Tok::LBrace) {
            self.advance();
            let elems = self.array_lit_elems()?;
            Ok(Expr::ArrayLit {
                elems,
                elem_ty: None,
            })
        } else {
            self.expression()
        }
    }

    /// Heuristic: two identifiers in a row (`Type name`) with the type not being
    /// a value keyword — a local declaration. Array types (`int[] a`) are
    /// handled by skipping the `[]` before the name.
    fn looks_like_decl(&self) -> bool {
        // `final` is a legal modifier on a local declaration (and the classic
        // spelling of a lambda-capturable local). It constrains reassignment,
        // which `javac` has already checked, so javars parses and drops it.
        let mut start = self.pos;
        if matches!(&self.toks[start].kind, Tok::Ident(w) if w == "final")
            && matches!(self.toks[start + 1].kind, Tok::Ident(_))
        {
            start += 1;
        }
        let t0 = &self.toks[start].kind;
        let is_type = matches!(t0, Tok::Ident(_));
        if !is_type {
            return false;
        }
        let mut j = start + 1;
        // Step over a package qualifier (`java.util.List xs`) or an enclosing
        // class (`T.Point p`), on the same rule [`Parser::simple_type_name`]
        // uses: a lowercase segment is a package and continues, and a segment
        // whose *successor* is capitalised names an enclosing type. An
        // expression like `obj.field = 1` or `Color.RED;` walks the same path
        // and then fails the trailing-identifier test below, so neither is a
        // declaration.
        while matches!(self.toks[j].kind, Tok::Dot)
            && matches!(
                (&self.toks[j - 1].kind, self.toks.get(j + 1).map(|t| &t.kind)),
                (Tok::Ident(w), Some(Tok::Ident(n)))
                    if w.starts_with(|c: char| c.is_lowercase())
                        || n.starts_with(|c: char| c.is_uppercase())
            )
        {
            j += 2;
        }
        // optional generic type arguments on the type (`List<String> xs`)
        if matches!(self.toks[j].kind, Tok::Lt) {
            let mut depth = 0;
            while j < self.toks.len() {
                match &self.toks[j].kind {
                    Tok::Lt => depth += 1,
                    t if t.generic_closers() > 0 => {
                        depth -= t.generic_closers();
                        if depth <= 0 {
                            j += 1;
                            break;
                        }
                    }
                    Tok::Eof => return false,
                    _ => {}
                }
                j += 1;
            }
        }
        // optional array brackets on the type
        while matches!(self.toks[j].kind, Tok::LBracket)
            && matches!(self.toks.get(j + 1).map(|t| &t.kind), Some(Tok::RBracket))
        {
            j += 2;
        }
        matches!(self.toks[j].kind, Tok::Ident(_))
    }

    fn if_stmt(&mut self) -> Result<StmtKind, String> {
        self.eat(&Tok::If)?;
        self.eat(&Tok::LParen)?;
        let cond = self.expression()?;
        self.eat(&Tok::RParen)?;
        let then = self.braced_or_single()?;
        let els = if self.is(&Tok::Else) {
            self.advance();
            self.braced_or_single()?
        } else {
            vec![]
        };
        Ok(StmtKind::If { cond, then, els })
    }

    fn while_stmt(&mut self) -> Result<StmtKind, String> {
        self.eat(&Tok::While)?;
        self.eat(&Tok::LParen)?;
        let cond = self.expression()?;
        self.eat(&Tok::RParen)?;
        let line = self.line();
        let body = self.braced_or_single()?;
        let body = self.time_sliced(Some(&cond), body, line);
        Ok(StmtKind::While { cond, body })
    }

    /// Both `for` forms: the enhanced `for (T x : arr)` and the C-style
    /// `for (init; cond; update)`. The two are told apart by a probe for the
    /// `<type> <name> :` header — a C-style init clause always has `=` or `;`
    /// where the enhanced form has `:`, so the probe is unambiguous.
    fn for_stmt(&mut self) -> Result<StmtKind, String> {
        self.eat(&Tok::For)?;
        self.eat(&Tok::LParen)?;
        if let Some((ty, name, is_final)) = self.try_foreach_header()? {
            let targs = self.last_targs.clone();
            let super_slots = self.last_super_slots.clone();
            let iter = self.expression()?;
            self.eat(&Tok::RParen)?;
            self.scope.push((name.clone(), ty.clone()));
            let body = self.braced_or_single()?;
            return Ok(StmtKind::ForEach {
                ty,
                targs,
                super_slots,
                name,
                is_final,
                iter,
                body,
            });
        }
        let init = self.for_clause(&Tok::Semi)?;
        self.eat(&Tok::Semi)?;
        let cond = if self.is(&Tok::Semi) {
            None
        } else {
            Some(self.expression()?)
        };
        self.eat(&Tok::Semi)?;
        let update = self.for_clause(&Tok::RParen)?;
        self.eat(&Tok::RParen)?;
        let line = self.line();
        let body = self.braced_or_single()?;
        let body = self.time_sliced(cond.as_ref(), body, line);
        Ok(StmtKind::For {
            init,
            cond,
            update,
            body,
        })
    }

    /// Parse a `for` header's init or update clause — a comma-separated list of
    /// simple statements, terminated by `end` (`;` for init, `)` for update).
    ///
    /// Java lets the init clause declare several variables of one type
    /// (`for (int i = 0, j = n; …)`), where only the first declarator names the
    /// type; the rest reuse it, so the type is carried across the commas.
    fn for_clause(&mut self, end: &Tok) -> Result<Vec<Stmt>, String> {
        let mut out = Vec::new();
        if self.is(end) {
            return Ok(out);
        }
        let line = self.line();
        out.push(Stmt::new(line, self.simple_statement(false)?));
        // A declaration clause has already swallowed its own comma-separated
        // declarators (`for (int i = 0, n = 3; …)` is one `Locals` statement),
        // so a comma left here separates statement *expressions*: `i++, j--`.
        while self.is(&Tok::Comma) {
            self.advance();
            let line = self.line();
            out.push(Stmt::new(line, self.simple_statement(false)?));
        }
        Ok(out)
    }

    /// Parse `synchronized (monitor) { body }`.
    ///
    /// javars runs one thread, so holding the monitor is unobservable and the
    /// lock itself is not modeled. What *is* observable is the rest of the
    /// statement's semantics, and those are kept: the monitor expression is
    /// evaluated exactly once (so `synchronized (next())` still calls `next`),
    /// and a `null` monitor throws `NullPointerException` before the body runs.
    /// Both fall out of desugaring to `if (m != null) { body } else { throw }` —
    /// the same shape try-with-resources uses, so no new node reaches the
    /// compiler.
    ///
    /// Java's own message names where the null came from
    /// (`… because the return value of "C.give()" is null`), which is the
    /// bytecode-slot provenance javars cannot reproduce; it keeps the operation
    /// half, exactly as every other javars NPE message does.
    fn synchronized_stmt(&mut self) -> Result<StmtKind, String> {
        self.uses_exceptions = true;
        let line = self.line();
        self.advance(); // `synchronized`
        self.eat(&Tok::LParen)?;
        let monitor = self.expression()?;
        self.eat(&Tok::RParen)?;
        self.eat(&Tok::LBrace)?;
        let body = self.block()?;
        if self.threads {
            return Ok(self.locked(monitor, body, line));
        }
        let npe = Stmt::new(
            line,
            StmtKind::Throw(Expr::NewObject {
                targs: None,
                class: "NullPointerException".to_string(),
                args: vec![Expr::Str(
                    "Cannot enter synchronized block because the monitor is null".to_string(),
                )],
                outer: None,
                line,
            }),
        );
        Ok(StmtKind::If {
            cond: Expr::Binary {
                op: BinOp::Ne,
                lhs: Box::new(monitor),
                rhs: Box::new(Expr::Var("null".to_string())),
            },
            then: body,
            els: vec![npe],
        })
    }

    /// `body` run holding `monitor`: the `monitorenter` / `monitorexit` pair
    /// `javac` emits, the exit in a `finally`. The monitor expression is
    /// evaluated once, into a local no Java name can collide with.
    fn locked(&mut self, monitor: Expr, body: Vec<Stmt>, line: u32) -> StmtKind {
        self.uses_exceptions = true;
        self.monitors += 1;
        let held = format!("#monitor{}", self.monitors);
        let on = |method: &str| {
            let args = vec![Expr::Var(held.clone())];
            Stmt::new(line, StmtKind::Expr(native_call(method, args, line)))
        };
        let hold = Stmt::new(
            line,
            StmtKind::Local {
                ty: "Object".to_string(),
                targs: Vec::new(),
                wildcard: false,
                super_slots: Vec::new(),
                name: held.clone(),
                init: Some(monitor),
                is_final: false,
            },
        );
        let run = Stmt::new(
            line,
            StmtKind::Try {
                body,
                catches: Vec::new(),
                finally_body: vec![on("monitorExit")],
            },
        );
        StmtKind::If {
            cond: Expr::Bool(true),
            then: vec![hold, on("monitorEnter"), run],
            els: Vec::new(),
        }
    }

    /// Let the other threads run once this one's time slice is used up, at the
    /// top of every iteration of a loop that could be waiting for them. A loop
    /// whose condition reads only locals cannot be: no other thread can change
    /// one.
    fn time_sliced(&self, cond: Option<&Expr>, mut body: Vec<Stmt>, line: u32) -> Vec<Stmt> {
        if self.threads && cond.is_none_or(|c| !self.reads_only_locals(c)) {
            let tick = StmtKind::Expr(native_call("tick", Vec::new(), line));
            body.insert(0, Stmt::new(line, tick));
        }
        body
    }

    /// Whether `e` is arithmetic and comparison over locals and constants. The
    /// constant `true` is not: such a loop ends by something its body reads.
    fn reads_only_locals(&self, e: &Expr) -> bool {
        match e {
            Expr::Var(v) => self.scope.iter().any(|(n, _)| n == v),
            Expr::Int(_) | Expr::Long(_) => true,
            Expr::Binary { lhs, rhs, .. } => {
                self.reads_only_locals(lhs) && self.reads_only_locals(rhs)
            }
            Expr::Field { recv, name } => name == "length" && self.reads_only_locals(recv),
            _ => false,
        }
    }

    /// Parse `try [(resources)] { .. } catch (Type name) { .. }* [finally { .. }]`.
    ///
    /// Try-with-resources is desugared here (see [`Parser::with_resources`]) so
    /// the compiler only ever sees the plain `try`/`catch`/`finally` node.
    /// Multi-catch (`catch (A | B e)`) does not reach this point: the lexer has
    /// no single `|` token, so it fails earlier with a lexical error.
    fn try_stmt(&mut self) -> Result<StmtKind, String> {
        self.uses_exceptions = true;
        self.advance(); // `try`
        let resources = if self.is(&Tok::LParen) {
            self.resource_spec()?
        } else {
            Vec::new()
        };
        self.eat(&Tok::LBrace)?;
        let body = self.block()?;
        let mut catches = Vec::new();
        while matches!(self.peek(), Tok::Ident(w) if w == "catch") {
            self.advance();
            self.eat(&Tok::LParen)?;
            // `final` on a catch parameter forbids assigning it.
            let is_final = matches!(self.peek(), Tok::Ident(w) if w == "final");
            if is_final {
                self.advance();
            }
            // `catch (A | B e)` — a multi-catch lists alternative types before
            // the one bound variable.
            let mut types = vec![self.type_name()?];
            while self.is(&Tok::Pipe) {
                self.advance();
                types.push(self.type_name()?);
            }
            let name = self.ident()?;
            self.eat(&Tok::RParen)?;
            self.eat(&Tok::LBrace)?;
            let mark = self.scope.len();
            let caught = if types.len() == 1 {
                types[0].clone()
            } else {
                "Exception".to_string()
            };
            self.scope.push((name.clone(), caught));
            let arm_body = self.block()?;
            self.scope.truncate(mark);
            catches.push(CatchArm {
                types,
                name,
                is_final,
                body: arm_body,
            });
        }
        // JLS 14.20: a `finally` clause is what is required, not a non-empty
        // one, so `try { … } finally { }` is a valid statement.
        let has_finally = matches!(self.peek(), Tok::Ident(w) if w == "finally");
        let finally_body = if has_finally {
            self.advance();
            self.eat(&Tok::LBrace)?;
            self.block()?
        } else {
            Vec::new()
        };
        if catches.is_empty() && !has_finally && resources.is_empty() {
            return Err(format!(
                "javars: `try` needs a `catch` or a `finally` (line {})",
                self.line()
            ));
        }
        if resources.is_empty() {
            return Ok(StmtKind::Try {
                body,
                catches,
                finally_body,
            });
        }
        Ok(Parser::with_resources(
            resources,
            body,
            catches,
            finally_body,
        ))
    }

    /// Parse a try-with-resources header `( <resource> ; … [;] )`, the cursor on
    /// the `(`. A resource is `Type name = expr`, `var name = expr`, or (Java 9)
    /// a bare name already holding an effectively-final reference.
    fn resource_spec(&mut self) -> Result<Vec<Resource>, String> {
        self.eat(&Tok::LParen)?;
        let mut out = Vec::new();
        loop {
            if self.is(&Tok::RParen) {
                self.advance();
                break;
            }
            // `final` on a resource declaration carries no meaning here.
            if matches!(self.peek(), Tok::Ident(w) if w == "final") {
                self.advance();
            }
            let line = self.line();
            // `try (existing)` — a bare name, no declaration.
            if matches!(self.peek(), Tok::Ident(_))
                && matches!(self.toks[self.pos + 1].kind, Tok::RParen | Tok::Semi)
            {
                let name = self.ident()?;
                out.push(Resource {
                    decl: None,
                    name,
                    line,
                });
            } else {
                let ty = self.type_name()?;
                let name = self.ident()?;
                self.eat(&Tok::Assign)?;
                let init = self.expression()?;
                out.push(Resource {
                    decl: Some((ty, init)),
                    name,
                    line,
                });
            }
            if self.is(&Tok::Semi) {
                self.advance();
            }
        }
        if out.is_empty() {
            return Err(format!(
                "javars: try-with-resources needs at least one resource (line {})",
                self.line()
            ));
        }
        Ok(out)
    }

    /// Desugar try-with-resources into the plain `try` nodes JLS 14.20.3.1
    /// specifies it as, one level per resource, innermost last declared:
    ///
    /// ```text
    /// final R r = init;
    /// Throwable #primary = null;
    /// try { <inner> }
    /// catch (Throwable #t) { #primary = #t; throw #t; }
    /// finally {
    ///     if (r != null) {
    ///         if (#primary != null) {
    ///             try { r.close(); } catch (Throwable #s) { #primary.addSuppressed(#s); }
    ///         } else {
    ///             r.close();
    ///         }
    ///     }
    /// }
    /// ```
    ///
    /// So resources close in reverse declaration order, before any
    /// `catch`/`finally` of the outer statement runs, and an exception a
    /// `close` throws while another is already propagating is recorded on that
    /// one rather than replacing it. The synthetic names contain `#`, which no
    /// identifier javars lexes from source can.
    fn with_resources(
        resources: Vec<Resource>,
        body: Vec<Stmt>,
        catches: Vec<CatchArm>,
        finally_body: Vec<Stmt>,
    ) -> StmtKind {
        let mut inner = body;
        for r in resources.into_iter().rev() {
            let line = r.line;
            let primary = format!("#twr_primary#{}", r.name);
            let thrown = format!("#twr_thrown#{}", r.name);
            let suppressed = format!("#twr_suppressed#{}", r.name);
            let var = |n: &str| Expr::Var(n.to_string());
            let not_null = |n: &str| Expr::Binary {
                op: BinOp::Ne,
                lhs: Box::new(var(n)),
                rhs: Box::new(var("null")),
            };
            let close = || {
                Stmt::new(
                    line,
                    StmtKind::Expr(Expr::MethodCall {
                        recv: Box::new(var(&r.name)),
                        method: "close".to_string(),
                        args: Vec::new(),
                        line,
                    }),
                )
            };
            let close_suppressing = Stmt::new(
                line,
                StmtKind::Try {
                    body: vec![close()],
                    catches: vec![CatchArm {
                        types: vec!["Throwable".to_string()],
                        name: suppressed.clone(),
                        is_final: false,
                        body: vec![Stmt::new(
                            line,
                            StmtKind::Expr(Expr::MethodCall {
                                recv: Box::new(var(&primary)),
                                method: "addSuppressed".to_string(),
                                args: vec![var(&suppressed)],
                                line,
                            }),
                        )],
                    }],
                    finally_body: Vec::new(),
                },
            );
            let finally_close = Stmt::new(
                line,
                StmtKind::If {
                    cond: not_null(&r.name),
                    then: vec![Stmt::new(
                        line,
                        StmtKind::If {
                            cond: not_null(&primary),
                            then: vec![close_suppressing],
                            els: vec![close()],
                        },
                    )],
                    els: Vec::new(),
                },
            );
            let record_primary = CatchArm {
                types: vec!["Throwable".to_string()],
                name: thrown.clone(),
                is_final: false,
                body: vec![
                    Stmt::new(
                        line,
                        StmtKind::Assign {
                            name: primary.clone(),
                            op: AssignOp::Assign,
                            value: var(&thrown),
                        },
                    ),
                    Stmt::new(line, StmtKind::Throw(var(&thrown))),
                ],
            };
            let primary_decl = Stmt::new(
                line,
                StmtKind::Local {
                    targs: Vec::new(),
                    wildcard: false,
                    super_slots: Vec::new(),
                    ty: "Throwable".to_string(),
                    name: primary.clone(),
                    init: Some(var("null")),
                    is_final: false,
                },
            );
            let guarded = Stmt::new(
                line,
                StmtKind::Try {
                    body: inner,
                    catches: vec![record_primary],
                    finally_body: vec![finally_close],
                },
            );
            inner = match r.decl {
                Some((ty, init)) => vec![
                    Stmt::new(
                        line,
                        StmtKind::Local {
                            targs: Vec::new(),
                            wildcard: false,
                            super_slots: Vec::new(),
                            ty,
                            name: r.name,
                            init: Some(init),
                            // A resource is implicitly `final` (JLS 14.20.3).
                            is_final: true,
                        },
                    ),
                    primary_decl,
                    guarded,
                ],
                None => vec![primary_decl, guarded],
            };
        }
        if catches.is_empty() && finally_body.is_empty() {
            // No outer handler: the declarations + guarded body are just a
            // block, which this parser models as an always-taken `if`.
            return StmtKind::If {
                cond: Expr::Bool(true),
                then: inner,
                els: Vec::new(),
            };
        }
        StmtKind::Try {
            body: inner,
            catches,
            finally_body,
        }
    }

    /// Probe for an enhanced-`for` header `<type> <name> :`, the cursor sitting
    /// just past the `(`. On a match the cursor is left on the iterable
    /// expression and the declared type + variable name are returned; otherwise
    /// the cursor is restored untouched so the C-style clauses can parse.
    fn try_foreach_header(&mut self) -> Result<Option<(String, String, bool)>, String> {
        if !self.looks_like_decl() {
            return Ok(None);
        }
        let save = self.pos;
        // `for (final String s : xs)` — the modifier is kept for the
        // definite-assignment pass.
        let is_final = matches!(self.peek(), Tok::Ident(w) if w == "final");
        if is_final {
            self.advance();
        }
        let ty = self.type_name()?;
        let name = self.ident()?;
        if self.is(&Tok::Colon) {
            self.advance();
            return Ok(Some((ty, name, is_final)));
        }
        self.pos = save;
        Ok(None)
    }

    /// Consume an optional label identifier following `break`/`continue`
    /// (`break outer;`). Returns `None` when the next token is the `;`.
    fn optional_label(&mut self) -> Option<String> {
        if let Tok::Ident(name) = self.peek().clone() {
            self.advance();
            Some(name)
        } else {
            None
        }
    }

    fn do_stmt(&mut self) -> Result<StmtKind, String> {
        self.eat(&Tok::Do)?;
        let line = self.line();
        let body = self.braced_or_single()?;
        self.eat(&Tok::While)?;
        self.eat(&Tok::LParen)?;
        let cond = self.expression()?;
        self.eat(&Tok::RParen)?;
        self.eat(&Tok::Semi)?;
        let body = self.time_sliced(Some(&cond), body, line);
        Ok(StmtKind::DoWhile { body, cond })
    }

    /// Parse `switch (disc) { (case E:|default:)+ stmts ... }`. Consecutive
    /// `case`/`default` labels with no statements between them share the body
    /// that follows (`case 1: case 2: body`), forming one [`SwitchGroup`].
    fn switch_stmt(&mut self) -> Result<StmtKind, String> {
        // An arrow `switch` used as a *statement* is the expression form with
        // its value discarded, and that is exactly how it is lowered: one shared
        // parser, one shared lowering, no fall-through logic to keep in step.
        if self.at_arrow_switch() {
            return Ok(StmtKind::Expr(self.switch_expr()?));
        }
        self.eat(&Tok::Switch)?;
        self.eat(&Tok::LParen)?;
        let disc = self.expression()?;
        self.eat(&Tok::RParen)?;
        self.eat(&Tok::LBrace)?;
        let mut groups = Vec::new();
        while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
            // Collect the run of labels that introduce this group.
            let mut labels = Vec::new();
            let mut is_default = false;
            let mut guard = None;
            loop {
                if self.is(&Tok::Case) {
                    self.advance();
                    loop {
                        labels.push(self.case_label()?);
                        if self.is(&Tok::Comma) {
                            self.advance();
                        } else {
                            break;
                        }
                    }
                    guard = self.case_guard()?;
                    self.eat(&Tok::Colon)?;
                } else if self.is(&Tok::Default) {
                    self.advance();
                    self.eat(&Tok::Colon)?;
                    is_default = true;
                } else {
                    break;
                }
            }
            if labels.is_empty() && !is_default {
                return Err(format!(
                    "javars: expected `case` or `default` in switch body (line {})",
                    self.line()
                ));
            }
            // Statements up to the next label or the closing brace.
            let mut body = Vec::new();
            while !self.is(&Tok::Case)
                && !self.is(&Tok::Default)
                && !self.is(&Tok::RBrace)
                && !self.is(&Tok::Eof)
            {
                body.push(self.statement()?);
            }
            groups.push(SwitchGroup {
                labels,
                is_default,
                guard,
                body,
            });
        }
        self.eat(&Tok::RBrace)?;
        Ok(StmtKind::Switch { disc, groups })
    }

    /// True when the `switch` at the cursor uses the arrow form. The two forms
    /// differ only at the first label's terminator (`->` vs `:`), so the decision
    /// needs a scan past the discriminant's parentheses to that token.
    fn at_arrow_switch(&self) -> bool {
        if !self.is(&Tok::Switch) {
            return false;
        }
        let mut j = self.pos + 1;
        let mut depth = 0usize;
        // Skip `( disc )`.
        loop {
            match self.toks.get(j).map(|t| &t.kind) {
                Some(Tok::LParen) => depth += 1,
                Some(Tok::RParen) => {
                    depth -= 1;
                    if depth == 0 {
                        j += 1;
                        break;
                    }
                }
                Some(Tok::Eof) | None => return false,
                _ => {}
            }
            j += 1;
        }
        // `{ case <labels> ->` / `{ default ->`.
        if !matches!(self.toks.get(j).map(|t| &t.kind), Some(Tok::LBrace)) {
            return false;
        }
        j += 1;
        let mut depth = 0usize;
        loop {
            match self.toks.get(j).map(|t| &t.kind) {
                Some(Tok::Arrow) if depth == 0 => return true,
                Some(Tok::Colon) if depth == 0 => return false,
                // A label may itself contain parentheses; only a top-level
                // terminator decides the form.
                Some(Tok::LParen) => depth += 1,
                Some(Tok::RParen) => depth = depth.saturating_sub(1),
                Some(Tok::RBrace) | Some(Tok::Eof) | None => return false,
                _ => {}
            }
            j += 1;
        }
    }

    /// Parse an arrow `switch` expression, the cursor on `switch`.
    fn switch_expr(&mut self) -> Result<Expr, String> {
        let line = self.line();
        self.eat(&Tok::Switch)?;
        self.eat(&Tok::LParen)?;
        let disc = self.expression()?;
        self.eat(&Tok::RParen)?;
        self.eat(&Tok::LBrace)?;
        let mut arms = Vec::new();
        // Labels of colon-form arms with an empty body, waiting to be folded
        // into the next arm that has one (`case 1: case 2: yield x;`).
        let mut grouped: Vec<Expr> = Vec::new();
        while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
            let mut labels = Vec::new();
            let mut is_default = false;
            if self.is(&Tok::Default) {
                self.advance();
                is_default = true;
            } else {
                self.eat(&Tok::Case)?;
                loop {
                    labels.push(self.case_label()?);
                    if self.is(&Tok::Comma) {
                        self.advance();
                    } else {
                        break;
                    }
                }
            }
            let guard = self.case_guard()?;
            // Java allows both arm forms in a switch *expression*: `case X ->`
            // and the classic `case X:`. In the colon form every arm must
            // complete with `yield` or `throw`, so there is no fall-through
            // value to model — only an empty arm falls through, and that just
            // groups its labels onto the next one.
            if self.is(&Tok::Colon) {
                self.advance();
                self.switch_expr_depth += 1;
                let mut stmts = Vec::new();
                while !self.is(&Tok::Case)
                    && !self.is(&Tok::Default)
                    && !self.is(&Tok::RBrace)
                    && !self.is(&Tok::Eof)
                {
                    stmts.push(self.statement()?);
                }
                self.switch_expr_depth -= 1;
                if stmts.is_empty() && !is_default {
                    grouped.extend(labels);
                    continue;
                }
                labels.splice(0..0, grouped.drain(..));
                arms.push(SwitchArm {
                    labels,
                    is_default,
                    guard,
                    body: SwitchArmBody::Block(stmts),
                });
                continue;
            }
            self.eat(&Tok::Arrow)?;
            // Inside an arm body `yield` is a keyword; outside it stays an
            // ordinary identifier, which is what Java's contextual rule says.
            self.switch_expr_depth += 1;
            let body = if self.is(&Tok::LBrace) {
                self.advance();
                SwitchArmBody::Block(self.block()?)
            } else if matches!(self.peek(), Tok::Ident(w) if w == "throw") {
                // `case X -> throw new Foo();` — the one statement form an
                // unbraced arm may take. It never produces a value.
                SwitchArmBody::Block(vec![self.statement()?])
            } else {
                let e = self.expression()?;
                self.eat(&Tok::Semi)?;
                SwitchArmBody::Expr(Box::new(e))
            };
            self.switch_expr_depth -= 1;
            arms.push(SwitchArm {
                labels,
                is_default,
                guard,
                body,
            });
        }
        self.eat(&Tok::RBrace)?;
        Ok(Expr::SwitchExpr {
            disc: Box::new(disc),
            arms,
            line,
        })
    }

    /// One `case` label: a *type pattern* (`case Circle c`) or a constant
    /// expression (`case 1`, `case RED`, `case "x"`, `case null`).
    ///
    /// The two are told apart by shape rather than by looking up the name: a
    /// type pattern is an identifier, optional type arguments, then a *second*
    /// identifier, and no constant label has that shape — an enum constant, a
    /// `static final` name and a literal are each one token where the label
    /// ends. The binding is optional so `case Circle` (a type pattern with no
    /// variable, legal in a `switch` over a sealed type) is one too, but only
    /// when the discriminant is not an enum; that ambiguity is resolved in the
    /// compiler, which knows the discriminant's type, by treating a bare
    /// identifier as a constant.
    fn case_label(&mut self) -> Result<Expr, String> {
        if let Tok::Ident(class) = self.peek().clone() {
            let mut j = self.pos + 1;
            if matches!(self.toks[j].kind, Tok::Lt) {
                let mut depth = 0;
                while j < self.toks.len() {
                    match &self.toks[j].kind {
                        Tok::Lt => depth += 1,
                        t if t.generic_closers() > 0 => {
                            depth -= t.generic_closers();
                            if depth <= 0 {
                                j += 1;
                                break;
                            }
                        }
                        Tok::Eof => break,
                        _ => {}
                    }
                    j += 1;
                }
            }
            // `case int[] ia` — an array type pattern.
            let mut class = class;
            while matches!(self.toks[j].kind, Tok::LBracket)
                && matches!(self.toks.get(j + 1).map(|t| &t.kind), Some(Tok::RBracket))
            {
                class.push_str("[]");
                j += 2;
            }
            // `case Pt(int x, int y)` — a record pattern, told apart by the
            // `(` that no constant label can have here.
            if matches!(self.toks[j].kind, Tok::LParen) {
                self.pos = j;
                let (binding, components) = self.pattern_tail()?;
                return Ok(Expr::TypePattern {
                    class,
                    binding,
                    components,
                });
            }
            if let Tok::Ident(binding) = &self.toks[j].kind {
                // `when` is a contextual keyword: `case Foo when …` is a guarded
                // *constant* label, not a pattern binding named `when`.
                if binding != "when" {
                    let binding = binding.clone();
                    self.pos = j + 1;
                    return Ok(Expr::TypePattern {
                        class,
                        binding: Some(binding),
                        components: Vec::new(),
                    });
                }
            }
        }
        // Below the ternary, so the label's terminator (`:` or `->`) is not
        // swallowed.
        self.binary(0)
    }

    /// What follows a pattern's type: a binding name, a record pattern's
    /// component list, or neither.
    ///
    /// `(` opens a **record pattern**, whose components are themselves patterns
    /// — `Pt(int x, int y)`, and nested — so this recurses. Java 21 dropped the
    /// named record pattern, so a component list is never followed by a
    /// binding. An identifier is a plain type pattern's binding, and anything
    /// else is a bare type test with neither.
    fn pattern_tail(&mut self) -> Result<(Option<String>, Vec<Expr>), String> {
        if self.is(&Tok::LParen) {
            self.advance();
            let mut components = Vec::new();
            if !self.is(&Tok::RParen) {
                loop {
                    components.push(self.component_pattern()?);
                    if self.is(&Tok::Comma) {
                        self.advance();
                    } else {
                        break;
                    }
                }
            }
            self.eat(&Tok::RParen)?;
            return Ok((None, components));
        }
        let binding = match self.peek() {
            Tok::Ident(_) => Some(self.ident()?),
            _ => None,
        };
        Ok((binding, Vec::new()))
    }

    /// One component of a record pattern: `int x`, `var v`, `String s`, or a
    /// nested `Pt(int a, int b)`.
    ///
    /// A component's type is always written out (there is no bare binding), so
    /// this reads the type and then defers to [`Parser::pattern_tail`] for the
    /// rest — which is what makes the nesting fall out rather than needing its
    /// own case.
    fn component_pattern(&mut self) -> Result<Expr, String> {
        let class = self.type_name()?;
        let (binding, components) = self.pattern_tail()?;
        Ok(Expr::TypePattern {
            class,
            binding,
            components,
        })
    }

    /// A `when <expr>` guard following a `case` label list, if there is one.
    fn case_guard(&mut self) -> Result<Option<Expr>, String> {
        if !matches!(self.peek(), Tok::Ident(w) if w == "when") {
            return Ok(None);
        }
        self.advance();
        Ok(Some(self.binary(0)?))
    }

    // ── expressions (precedence climbing) ─────────────────────────────────

    /// A full expression: a binary/precedence-climbed operand optionally
    /// followed by the ternary `? then : els`. The ternary binds looser than
    /// every binary operator and is right-associative — `a ? b : c ? d : e`
    /// parses as `a ? b : (c ? d : e)` because the `els` branch recurses through
    /// `expression`.
    fn expression(&mut self) -> Result<Expr, String> {
        // A lambda is recognised before any operator parsing, because its
        // parameter list is not an expression: `(a, b) -> …` would otherwise be
        // parsed as a parenthesized `a` followed by a stray comma.
        if let Some(lambda) = self.try_lambda()? {
            return Ok(lambda);
        }
        let cond = self.binary(0)?;
        if self.is(&Tok::Question) {
            self.advance();
            let then = self.expression()?;
            self.eat(&Tok::Colon)?;
            let els = self.expression()?;
            return Ok(Expr::Ternary {
                cond: Box::new(cond),
                then: Box::new(then),
                els: Box::new(els),
            });
        }
        // Assignment binds loosest of all and is right-associative, so
        // `a = b = 0` is `a = (b = 0)`. Only an lvalue takes it; anything else
        // leaves the operator for the caller to reject.
        if let Some(op) = assign_op(self.peek()) {
            if matches!(cond, Expr::Var(_) | Expr::Index { .. } | Expr::Field { .. }) {
                let line = self.line();
                self.advance();
                let value = self.expression()?;
                return Ok(Expr::Assign {
                    target: Box::new(cond),
                    op,
                    value: Box::new(value),
                    line,
                });
            }
        }
        Ok(cond)
    }

    fn binary(&mut self, min_bp: u8) -> Result<Expr, String> {
        let mut lhs = self.unary()?;
        loop {
            // `instanceof` is a relational operator (binding power 4) whose
            // right-hand side is a type name, not an expression.
            if matches!(self.peek(), Tok::Ident(w) if w == "instanceof") && BP_RELATIONAL >= min_bp
            {
                self.advance();
                // The type is read the way every other type position reads one,
                // so a qualified name works here too: `o instanceof Map.Entry`
                // flattens to `Entry` and `o instanceof java.util.List` to
                // `List`. `ident()` alone stopped at the first segment and left
                // the `.` for the expression parser, which then reported a
                // missing `)`.
                let mut class = self.simple_type_name()?;
                // `o instanceof List<?>` — the type argument is erased, so it is
                // parsed and discarded exactly as every other type position's is.
                self.skip_generics();
                // `o instanceof int[]` — an array type, answered from the type
                // the array's creation recorded.
                while self.is(&Tok::LBracket)
                    && matches!(self.toks[self.pos + 1].kind, Tok::RBracket)
                {
                    self.advance();
                    self.advance();
                    class.push_str("[]");
                }
                // A *type pattern* names a variable after the type
                // (`o instanceof String s`), which Java binds to the tested
                // value wherever the pattern definitely matched. An identifier
                // is the only thing that can follow the type here — every
                // operator, delimiter and keyword the grammar allows after a
                // relational operand is a different token — so the lookahead
                // needs no further disambiguation.
                let (binding, components) = self.pattern_tail()?;
                lhs = Expr::InstanceOf {
                    expr: Box::new(lhs),
                    class,
                    binding,
                    components,
                };
                continue;
            }
            let Some((op, bp)) = binop(self.peek()) else {
                break;
            };
            if bp < min_bp {
                break;
            }
            self.advance();
            let rhs = self.binary(bp + 1)?;
            lhs = Expr::Binary {
                op,
                lhs: Box::new(lhs),
                rhs: Box::new(rhs),
            };
        }
        Ok(lhs)
    }

    /// Parse a lambda if the cursor is at one, else leave the cursor untouched.
    ///
    /// Two spellings start a lambda: a bare `x ->`, and a parenthesized
    /// parameter list `(…) ->`. Only the arrow distinguishes the second from a
    /// parenthesized expression, so the decision needs a scan to the matching
    /// `)` before any token is consumed.
    fn try_lambda(&mut self) -> Result<Option<Expr>, String> {
        let line = self.line();
        // `x -> …`
        if matches!(self.peek(), Tok::Ident(_)) && self.toks[self.pos + 1].kind == Tok::Arrow {
            let name = self.ident()?;
            self.eat(&Tok::Arrow)?;
            let body = self.lambda_body()?;
            self.uses_functional = true;
            return Ok(Some(Expr::Lambda {
                params: vec![name],
                finals: Vec::new(),
                body,
                line,
            }));
        }
        if !self.is(&Tok::LParen) {
            return Ok(None);
        }
        // `(…) -> …` — scan to the matching `)` and require an arrow after it.
        let mut depth = 0usize;
        let mut j = self.pos;
        loop {
            match &self.toks[j].kind {
                Tok::LParen => depth += 1,
                Tok::RParen => {
                    depth -= 1;
                    if depth == 0 {
                        break;
                    }
                }
                Tok::Eof => return Ok(None),
                _ => {}
            }
            j += 1;
        }
        if self.toks[j + 1].kind != Tok::Arrow {
            return Ok(None);
        }
        self.eat(&Tok::LParen)?;
        let (mut params, mut finals) = (Vec::new(), Vec::new());
        while !self.is(&Tok::RParen) {
            // `final` is a legal modifier on an explicitly-typed parameter.
            let is_final = matches!(self.peek(), Tok::Ident(w) if w == "final");
            if is_final {
                self.advance();
            }
            finals.push(is_final);
            // An explicitly-typed parameter (`(int a, String b) -> …`) is two
            // identifiers; an inferred one (`(a, b) -> …`) is one. The declared
            // type is erased, as every other javars declared type is.
            if matches!(self.peek(), Tok::Ident(_) | Tok::Void)
                && matches!(
                    self.toks[self.pos + 1].kind,
                    Tok::Ident(_) | Tok::Lt | Tok::LBracket
                )
            {
                self.type_name()?;
            }
            params.push(self.ident()?);
            if self.is(&Tok::Comma) {
                self.advance();
            } else {
                break;
            }
        }
        self.eat(&Tok::RParen)?;
        self.eat(&Tok::Arrow)?;
        let body = self.lambda_body()?;
        self.uses_functional = true;
        Ok(Some(Expr::Lambda {
            params,
            finals,
            body,
            line,
        }))
    }

    /// A lambda's body: `{ statements }` or a single expression.
    fn lambda_body(&mut self) -> Result<LambdaBody, String> {
        if self.is(&Tok::LBrace) {
            self.advance();
            return Ok(LambdaBody::Block(self.block()?));
        }
        Ok(LambdaBody::Expr(Box::new(self.expression()?)))
    }

    fn unary(&mut self) -> Result<Expr, String> {
        // A cast shares its opening `(` with a parenthesized expression, so it
        // is probed (without consuming anything on a miss) before the prefix
        // operators — `(int) -x` is a cast of a negation, not a negation.
        if let Some(cast) = self.try_cast()? {
            return Ok(cast);
        }
        match self.peek() {
            Tok::Minus => {
                self.advance();
                Ok(Expr::Unary {
                    op: UnOp::Neg,
                    rhs: Box::new(self.unary()?),
                })
            }
            // Java's unary `+` leaves the value alone, but it is not a no-op:
            // JLS 5.6.1 promotes a `byte`/`short`/`char` operand to `int`, and
            // for `char` that is visible in the result's rendering. Dropping the
            // node here made `+c` a `char` again, so `"" + +c` printed the
            // letter where Java prints its code point.
            Tok::Plus => {
                self.advance();
                Ok(Expr::Unary {
                    op: UnOp::Plus,
                    rhs: Box::new(self.unary()?),
                })
            }
            Tok::Not => {
                self.advance();
                Ok(Expr::Unary {
                    op: UnOp::Not,
                    rhs: Box::new(self.unary()?),
                })
            }
            Tok::Tilde => {
                self.advance();
                Ok(Expr::Unary {
                    op: UnOp::BitNot,
                    rhs: Box::new(self.unary()?),
                })
            }
            // `++i` / `--i`: update first, and the expression's value is the
            // *new* one. The operand is a whole lvalue, not just an identifier:
            // `++a[i]` and `++p.n` are as valid as `++i`, and parsing only an
            // identifier rejected them outright.
            Tok::PlusPlus | Tok::MinusMinus => {
                let inc = self.is(&Tok::PlusPlus);
                let line = self.line();
                self.advance();
                match self.postfix()? {
                    Expr::Var(name) => Ok(Expr::PreIncDec { name, inc }),
                    target => Ok(Expr::IncDec {
                        target: Box::new(target),
                        inc,
                        post: false,
                        line,
                    }),
                }
            }
            _ => self.postfix(),
        }
    }

    /// Parse `(Type) operand` if the cursor is at one, else leave the cursor
    /// untouched and return `None`.
    ///
    /// `(x)` opens both a cast and a parenthesized expression, and only what
    /// follows the `)` tells them apart. Java's rule, reproduced here: a
    /// *primitive* type name is always a cast (`(int) -x`), while a reference
    /// type name is a cast only when the next token can start an operand —
    /// `(a) - b` is a subtraction, `(a) b` and `(Integer) o` are casts.
    fn try_cast(&mut self) -> Result<Option<Expr>, String> {
        if !self.is(&Tok::LParen) {
            return Ok(None);
        }
        let at = |j: usize| self.toks.get(j).map(|t| &t.kind).unwrap_or(&Tok::Eof);
        let mut j = self.pos + 1;
        let Tok::Ident(head) = at(j) else {
            return Ok(None);
        };
        let head = head.clone();
        // A qualified name (`java.util.List`) keys on its simple name, which is
        // what every other javars type lookup uses.
        let mut name = head.clone();
        j += 1;
        let qualified = matches!(at(j), Tok::Dot);
        while matches!(at(j), Tok::Dot) {
            let Tok::Ident(seg) = at(j + 1) else {
                return Ok(None);
            };
            name = seg.clone();
            j += 2;
        }
        // Type arguments are erased from the cast's class, so they are stepped
        // over here and read for static typing once this is known to be a cast.
        let lt_at = matches!(at(j), Tok::Lt).then_some(j);
        if matches!(at(j), Tok::Lt) {
            let mut depth = 0;
            loop {
                match at(j) {
                    Tok::Lt => depth += 1,
                    Tok::Eof => return Ok(None),
                    t if t.generic_closers() > 0 => {
                        depth -= t.generic_closers();
                        if depth <= 0 {
                            j += 1;
                            break;
                        }
                    }
                    _ => {}
                }
                j += 1;
            }
        }
        while matches!(at(j), Tok::LBracket) && matches!(at(j + 1), Tok::RBracket) {
            name.push_str("[]");
            j += 2;
        }
        if !matches!(at(j), Tok::RParen) {
            return Ok(None);
        }
        let primitive = matches!(
            name.as_str(),
            "int" | "long" | "short" | "byte" | "char" | "float" | "double" | "boolean"
        );
        // `instanceof` reads as an identifier but continues the *enclosing*
        // expression, so it must not be mistaken for a cast operand.
        let starts_operand = match at(j + 1) {
            Tok::Ident(w) => w != "instanceof",
            Tok::Str(_)
            | Tok::Char(_)
            | Tok::Int(_)
            | Tok::Long(_)
            | Tok::Float(_)
            | Tok::Float32(_)
            | Tok::True
            | Tok::False
            | Tok::LParen
            | Tok::Not
            | Tok::Tilde
            | Tok::New => true,
            _ => false,
        };
        if !primitive && !starts_operand {
            return Ok(None);
        }
        let line = self.toks[j].line;
        let mut targs = match lt_at {
            Some(p) if !name.ends_with("[]") => {
                self.pos = p;
                self.type_args()
            }
            _ => Vec::new(),
        };
        // A cast to a type variable (`(T) o`, `(T[]) new Object[n]`) is a cast
        // to its erasure, the unchecked cast `javac` warns about — never a
        // check against a class that happens to share the variable's name.
        // It erases as [`Parser::type_name`] erases a declaration: to
        // `Object`, recording the variable itself as the bare form's one
        // argument.
        if !qualified && self.type_params.contains(&head) {
            let dims = name[head.len()..].to_string();
            if dims.is_empty() {
                targs = vec![format!("#{head}")];
            }
            name = format!("Object{dims}");
        }
        self.pos = j + 1;
        // JLS 15.16: a reference cast may also apply to a lambda, which gives
        // the lambda its target type (`(Runnable) () -> go()`, `(UnaryOperator<T>)
        // x -> x`). A lambda is not a unary operand, so it is tried first.
        let lambda = if primitive { None } else { self.try_lambda()? };
        let expr = match lambda {
            Some(l) => l,
            None => self.unary()?,
        };
        Ok(Some(Expr::Cast {
            ty: name,
            targs,
            expr: Box::new(expr),
            line,
        }))
    }

    /// Parse a primary followed by any postfix chain: `.method(args)` instance
    /// method calls, `.field` field access (an array's `.length` or an instance
    /// field), and `[index]` array indexing. Chains compose left-to-right
    /// (`grid[i][j]`, `s.substring(1).length()`, `p.next.value`).
    fn postfix(&mut self) -> Result<Expr, String> {
        let mut e = self.primary()?;
        loop {
            if self.is(&Tok::Dot) {
                let line = self.line();
                self.advance();
                // `outer.new Inner(…)` — a *qualified* class instance creation:
                // `outer` is the enclosing instance the inner class holds.
                if self.is(&Tok::New) {
                    e = match self.new_expr()? {
                        Expr::NewObject {
                            class,
                            args,
                            targs,
                            line,
                            ..
                        } => Expr::NewObject {
                            class,
                            args,
                            targs,
                            outer: Some(Box::new(e)),
                            line,
                        },
                        _ => {
                            return Err(format!(
                                "javars: a qualified `new` of an array or an anonymous class is not modeled (line {line})"
                            ))
                        }
                    };
                    continue;
                }
                // An *explicit* generic method type argument
                // (`Optional.<String>empty()`, `Collections.<Integer>emptyList()`)
                // sits between the dot and the method name. Java erases it, and
                // it is the only thing that can appear there, so it is skipped
                // like every other type-argument group.
                // `T.class` — the class literal. `class` is a keyword, so it
                // never reaches `ident()`; without this arm the selector
                // reported "expected an identifier but found Class".
                if self.is(&Tok::Class) {
                    self.advance();
                    let name = class_lit_name(&e).ok_or_else(|| {
                        format!("javars: `.class` needs a type name on line {line}")
                    })?;
                    e = Expr::ClassLit(name);
                    continue;
                }
                self.skip_generics();
                let member = self.ident()?;
                if strict_math_alias(&e, &member) {
                    e = Expr::Var("Math".to_string());
                }
                // `java.time.LocalDate.of(…)` names the library type its simple
                // name does, and `Thread.State.NEW` the one standing for it.
                if package_rooted(&e) && self.library.has(&member) && !self.is(&Tok::LParen) {
                    e = Expr::Var(member);
                    continue;
                }
                if let Expr::Var(outer) = &e {
                    if let Some(d) = crate::jdklib::qualified(outer, &member) {
                        e = Expr::Var(d.to_string());
                        continue;
                    }
                }
                // A package-qualified functional interface or `Collections`
                // (`java.util.Comparator.naturalOrder()`) needs the prelude
                // exactly as its simple name does in the bare-identifier arm.
                if package_rooted(&e)
                    && (crate::prelude::is_functional(&member) || member == "Collections")
                {
                    self.uses_functional = true;
                }
                if self.is(&Tok::LParen) {
                    let args = self.call_args()?;
                    if is_monitor_call(&member, args.len()) {
                        e = monitor_call(&member, e, args, line);
                        continue;
                    }
                    // `Map.Entry.comparingByKey()` / `comparingByValue()`, and
                    // the one-comparator forms: `Map.Entry`'s statics are
                    // comparators, declared with `Comparator`'s in the prelude,
                    // so the receiver becomes `Comparator`.
                    let entry_owner = match &e {
                        Expr::Field { recv, name } => {
                            name == "Entry" && matches!(&**recv, Expr::Var(m) if m == "Map")
                        }
                        Expr::Var(v) => v == "Entry",
                        _ => false,
                    };
                    if entry_owner
                        && matches!(member.as_str(), "comparingByKey" | "comparingByValue")
                    {
                        self.uses_functional = true;
                        e = Expr::Var("Comparator".to_string());
                    }
                    e = Expr::MethodCall {
                        recv: Box::new(e),
                        method: member,
                        args,
                        line,
                    };
                } else if member == "CASE_INSENSITIVE_ORDER"
                    && matches!(&e, Expr::Var(c) if c == "String")
                {
                    // `String.CASE_INSENSITIVE_ORDER` is the comparator whose
                    // `compare` is `compareToIgnoreCase` — the JDK documents
                    // the method as "the same as" this comparator — so it is
                    // that lambda. `#` keeps the parameters out of the user's
                    // namespace.
                    self.uses_functional = true;
                    let (a, b) = ("#ci0".to_string(), "#ci1".to_string());
                    // Cast to its interface, so a member call straight on it
                    // (`String.CASE_INSENSITIVE_ORDER.reversed()`) has the
                    // static type a field read would.
                    let lambda = Expr::Lambda {
                        params: vec![a.clone(), b.clone()],
                        finals: Vec::new(),
                        body: LambdaBody::Expr(Box::new(Expr::MethodCall {
                            recv: Box::new(Expr::Var(a)),
                            method: "compareToIgnoreCase".to_string(),
                            args: vec![Expr::Var(b)],
                            line,
                        })),
                        line,
                    };
                    e = Expr::Cast {
                        ty: "Comparator".to_string(),
                        targs: Vec::new(),
                        expr: Box::new(lambda),
                        line,
                    };
                } else if package_rooted(&e)
                    && member.starts_with(|c: char| c.is_ascii_uppercase())
                    && !(self.is(&Tok::Dot) && matches!(self.toks[self.pos + 1].kind, Tok::Class))
                {
                    // A package-qualified type (`java.util.Comparator`) is its
                    // simple name, which every type is keyed on — so a static
                    // call or constant through it (`java.util.Comparator
                    // .comparing(…)`, `java.lang.Integer.MAX_VALUE`) is typed
                    // and lowered exactly as the unqualified spelling. A class
                    // literal keeps the qualified spelling it names.
                    e = Expr::Var(member);
                } else {
                    e = Expr::Field {
                        recv: Box::new(e),
                        name: member,
                    };
                }
            } else if self.is(&Tok::ColonColon) {
                let line = self.line();
                self.advance();
                // `Type::new` is a constructor reference; everything else names
                // a method.
                let method = if self.is(&Tok::New) {
                    self.advance();
                    "new".to_string()
                } else {
                    self.ident()?
                };
                self.uses_functional = true;
                // A package-qualified type (`java.util.TreeMap::new`) keys on
                // its simple name, as it does in every other position.
                if let Expr::Field { recv, name } = &e {
                    if package_rooted(recv) {
                        e = Expr::Var(name.clone());
                    }
                }
                if strict_math_alias(&e, &method) {
                    e = Expr::Var("Math".to_string());
                }
                e = Expr::MethodRef {
                    recv: Box::new(e),
                    method,
                    line,
                };
            } else if self.is(&Tok::LBracket)
                && matches!(e, Expr::Var(_))
                && matches!(self.toks[self.pos + 1].kind, Tok::RBracket)
            {
                // `String[]::new` / `int[][]::new` — an array constructor
                // reference. `T[]` is never an expression on its own, so an
                // empty bracket pair after a name can only be this.
                let line = self.line();
                let Expr::Var(base) = &e else { unreachable!() };
                let mut ty = base.clone();
                while self.is(&Tok::LBracket)
                    && matches!(self.toks[self.pos + 1].kind, Tok::RBracket)
                {
                    self.advance();
                    self.advance();
                    ty.push_str("[]");
                }
                // `int[].class` — the array class literal.
                if self.is(&Tok::Dot) && self.toks[self.pos + 1].kind == Tok::Class {
                    self.advance();
                    self.advance();
                    e = Expr::ClassLit(ty);
                    continue;
                }
                self.eat(&Tok::ColonColon)?;
                if !self.is(&Tok::New) {
                    return Err(format!(
                        "javars: expected `new` after `{ty}::` on line {line}"
                    ));
                }
                self.advance();
                self.uses_functional = true;
                e = Expr::MethodRef {
                    recv: Box::new(Expr::Var(ty)),
                    method: "new".to_string(),
                    line,
                };
            } else if self.is(&Tok::LBracket) {
                self.advance();
                let index = self.expression()?;
                self.eat(&Tok::RBracket)?;
                e = Expr::Index {
                    array: Box::new(e),
                    index: Box::new(index),
                };
            } else {
                break;
            }
        }
        // `a[i]++` / `p.n++`: a suffix update of the chain just parsed. A bare
        // `i++` never reaches here — `primary` consumes it — so only the array
        // and field forms are built, and they must keep the target expression so
        // the index or receiver is evaluated once.
        if matches!(e, Expr::Index { .. } | Expr::Field { .. })
            && matches!(self.peek(), Tok::PlusPlus | Tok::MinusMinus)
        {
            let inc = self.is(&Tok::PlusPlus);
            let line = self.line();
            self.advance();
            e = Expr::IncDec {
                target: Box::new(e),
                inc,
                post: true,
                line,
            };
        }
        Ok(e)
    }

    fn primary(&mut self) -> Result<Expr, String> {
        match self.peek().clone() {
            Tok::Int(n) => {
                self.advance();
                Ok(Expr::Int(n))
            }
            Tok::Long(n) => {
                self.advance();
                Ok(Expr::Long(n))
            }
            Tok::Float(f) => {
                self.advance();
                Ok(Expr::Float(f))
            }
            Tok::Float32(f) => {
                self.advance();
                Ok(Expr::Float32(f))
            }
            Tok::Str(s) => {
                self.advance();
                Ok(Expr::Str(s))
            }
            Tok::Char(c) => {
                self.advance();
                Ok(Expr::Char(c))
            }
            Tok::True => {
                self.advance();
                Ok(Expr::Bool(true))
            }
            Tok::False => {
                self.advance();
                Ok(Expr::Bool(false))
            }
            Tok::LParen => {
                self.advance();
                let e = self.expression()?;
                self.eat(&Tok::RParen)?;
                Ok(e)
            }
            Tok::New => self.new_expr(),
            // A `switch` *expression* — only the arrow form has one.
            Tok::Switch => self.switch_expr(),
            Tok::Ident(name) if name == "this" => {
                let line = self.line();
                self.advance();
                // `this(args)` is an explicit constructor invocation (JLS 8.8.7.1)
                // — a call, not a read of `this`. It is spelled as a `Call` named
                // `this`, the same shape `super(args)` already uses.
                if self.is(&Tok::LParen) {
                    let args = self.call_args()?;
                    return Ok(Expr::Call {
                        name: "this".to_string(),
                        args,
                        line,
                    });
                }
                Ok(Expr::This)
            }
            Tok::Ident(name) => {
                // `System.out.println(...)` / `.print(...)`, or a var read,
                // a bare-identifier call `name(args)`, or unsupported field
                // access.
                // `java.lang.System.out.println(...)` names the same stream its
                // simple form does. The package prefix is stepped over here
                // rather than in [`Parser::simple_type_name`] because
                // `System.out` is parsed as a dedicated node, not as a type.
                if name == "java"
                    && matches!(&self.toks[self.pos + 2].kind, Tok::Ident(w) if w == "lang")
                    && matches!(&self.toks[self.pos + 4].kind, Tok::Ident(w) if w == "System")
                {
                    self.advance(); // java
                    self.eat(&Tok::Dot)?;
                    self.advance(); // lang
                    self.eat(&Tok::Dot)?;
                    return self.system_out();
                }
                if name == "System" {
                    // `System.out::println` is a method *reference*, not a call:
                    // hand the stream back as a field access and let the postfix
                    // layer take the `::`.
                    if self.toks[self.pos + 3].kind == Tok::ColonColon {
                        self.advance(); // System
                        self.eat(&Tok::Dot)?;
                        let stream = self.ident()?;
                        return Ok(Expr::Field {
                            recv: Box::new(Expr::Var("System".to_string())),
                            name: stream,
                        });
                    }
                    return self.system_out();
                }
                let line = self.line();
                self.advance();
                // `i++` / `i--` in value position: the expression's value is the
                // variable's *old* value, with the update applied after (the
                // compiler's `Expr::PostIncDec` arm emits exactly that order).
                if matches!(self.peek(), Tok::PlusPlus | Tok::MinusMinus) {
                    let inc = self.is(&Tok::PlusPlus);
                    self.advance();
                    return Ok(Expr::PostIncDec { name, inc });
                }
                // `name(args...)` — a call. The compiler resolves it: the FFI
                // desugar target `__rust_compile(...)` and `rust { ... }`-exported
                // barewords lower to `fusevm::ffi`; any other name with no FFI
                // block present is an unresolved reference.
                if self.is(&Tok::LParen) {
                    let args = self.call_args()?;
                    // Inside an enum body the two statics every enum has are
                    // callable unqualified; they are the enum's own.
                    if let Some(en) = self.enclosing_enum.clone() {
                        if (name == "values" && args.is_empty())
                            || (name == "valueOf" && args.len() == 1)
                        {
                            return Ok(Expr::MethodCall {
                                recv: Box::new(Expr::Var(en)),
                                method: name,
                                args,
                                line,
                            });
                        }
                    }
                    if is_monitor_call(&name, args.len()) {
                        return Ok(monitor_call(&name, Expr::This, args, line));
                    }
                    return Ok(Expr::Call { name, args, line });
                }
                // Naming a functional interface pulls in the prelude that
                // declares it — and it can be named in an *expression* as well
                // as in a type position: `Comparator.naturalOrder()` writes it
                // as a static-call receiver and nowhere else, which is why
                // `Comparator` was ``cannot find symbol`` for a program that
                // used nothing but its statics.
                if crate::prelude::is_functional(&name) {
                    self.uses_functional = true;
                }
                // `Collections.reverseOrder` is lowered to `Comparator`'s own, so it
                // needs the prelude that declares `Comparator` too.
                if name == "Collections"
                    && self.is(&Tok::Dot)
                    && matches!(&self.toks[self.pos + 1].kind, Tok::Ident(m) if m == "reverseOrder")
                {
                    self.uses_functional = true;
                }
                // A trailing `.` (method/field access) is consumed by the
                // postfix layer above; a bare identifier is a variable read.
                Ok(Expr::Var(name))
            }
            other => Err(format!(
                "javars: unexpected token {other} in expression on line {}",
                self.line()
            )),
        }
    }

    /// Parse a `new` expression, the cursor sitting just past `new`:
    /// `new Type[size]` (default-valued array), `new Type[]{elems}` /
    /// `new Type[]{}` (array literal), or `new Class(args)` (object).
    fn new_expr(&mut self) -> Result<Expr, String> {
        let line = self.line();
        self.eat(&Tok::New)?;
        let mut ty = self.simple_type_name()?;
        // `new Outer.Nested()` — javars flattens nested types into one namespace
        // keyed by the *simple* name, so the qualifier names the same class the
        // bare `new Nested()` does and is dropped. A lowercase qualifier is a
        // package (`new java.util.ArrayList<>()`), which `simple_type_name` has
        // already consumed.
        while self.is(&Tok::Dot) && matches!(&self.toks[self.pos + 1].kind, Tok::Ident(_)) {
            self.advance();
            ty = self.ident()?;
        }
        // Diamond / explicit type arguments (`new Box<>()`, `new Box<Integer>()`)
        // — erased from the class, kept beside it for static typing.
        let targs = self.is(&Tok::Lt).then(|| self.type_args());
        if self.is(&Tok::LBracket) {
            self.advance();
            if self.is(&Tok::RBracket) {
                // `new T[]{…}` / `new T[][]{{…},{…}}` — an array literal with an
                // explicit element type. Each extra `[]` pair deepens the
                // element type by one dimension (`new int[][]` has `int[]`
                // elements), which is what a `var` binding needs to infer from.
                self.advance();
                let mut elem_ty = ty;
                while self.is(&Tok::LBracket) {
                    self.advance();
                    self.eat(&Tok::RBracket)?;
                    elem_ty.push_str("[]");
                }
                self.eat(&Tok::LBrace)?;
                let elems = self.array_lit_elems()?;
                return Ok(Expr::ArrayLit {
                    elems,
                    elem_ty: Some(elem_ty),
                });
            }
            // `new T[s0][s1]…[sK][]…` — collect the sized dimensions, then any
            // trailing unsized `[]` (whose elements default to null).
            let mut sizes = vec![self.expression()?];
            self.eat(&Tok::RBracket)?;
            let mut extra_dims = 0;
            while self.is(&Tok::LBracket) {
                self.advance();
                if self.is(&Tok::RBracket) {
                    self.advance();
                    extra_dims += 1;
                } else {
                    if extra_dims > 0 {
                        return Err(format!(
                            "javars: a sized array dimension cannot follow an empty one (line {line})"
                        ));
                    }
                    sizes.push(self.expression()?);
                    self.eat(&Tok::RBracket)?;
                }
            }
            return Ok(Expr::NewArray {
                elem_ty: ty,
                sizes,
                extra_dims,
            });
        }
        // `new Class(args)` — object construction. Constructing a modeled
        // `java.lang` throwable pulls in the exception prelude even when the
        // program never throws it (`Exception e = new Exception("x");`).
        if crate::prelude::is_throwable(&ty) {
            self.uses_exceptions = true;
        }
        let args = self.call_args()?;
        // `new I() { … }` — an anonymous class. When its body declares exactly
        // one method it *is* a lambda: the interface has one abstract method,
        // the body supplies it, and the enclosing locals it reads are captured
        // the same way. Desugaring to one reuses that whole path — including the
        // capture machinery, which is the part an anonymous class most needs.
        if self.is(&Tok::LBrace) {
            return self.anonymous_class(&ty, args, line);
        }
        Ok(Expr::NewObject {
            class: ty,
            args,
            targs,
            outer: None,
            line,
        })
    }

    /// Model an anonymous class body `new G(args) { … }`.
    ///
    /// The single-method form of an *interface* desugars to the lambda it
    /// abbreviates: the interface has one abstract method, the body supplies it,
    /// and the enclosing locals it reads are captured the same way. Keeping that
    /// form a lambda is what lets an anonymous `Comparator` or `Runnable` go
    /// everywhere a lambda already goes.
    ///
    /// Every other body is a real class with state — fields, an instance
    /// initializer, two or more methods, an override of an inherited
    /// `toString`/`equals`/`hashCode`, or a *class* supertype — and is lifted to
    /// one by [`Parser::lift_anonymous_class`].
    fn anonymous_class(&mut self, ty: &str, args: Vec<Expr>, line: u32) -> Result<Expr, String> {
        if let Some(e) = self.double_brace(ty, &args, line)? {
            return Ok(e);
        }
        let open = self.pos;
        let class_super = ty == "Object" || !args.is_empty() || self.is_class_name(ty);
        if !class_super {
            // Try the lambda form, restoring every piece of parser state the
            // attempt touched when the body turns out to be a class: a local type
            // declared inside the body renames its tokens and hoists itself.
            let toks = self.toks.clone();
            let (n_classes, n_methods) = (self.local_classes.len(), self.local_methods.len());
            let (counts, captures) = (self.local_counts.clone(), self.local_captures.clone());
            if let Some(lambda) = self.anonymous_lambda(ty, line)? {
                // javac still compiles it to a class, which takes the next
                // `Encloser$N`, and that is what its `getClass()` names.
                let binary = self.next_anonymous_name();
                return Ok(anonymous_named(lambda, binary, line));
            }
            self.toks = toks;
            self.local_classes.truncate(n_classes);
            self.local_methods.truncate(n_methods);
            self.local_counts = counts;
            self.local_captures = captures;
            self.pos = open;
        }
        self.lift_anonymous_class(ty, args, class_super, line)
    }

    /// `new ArrayList<>() {{ add(1); add(2); }}` — the "double brace"
    /// initialization of a JDK collection: an anonymous subclass whose only
    /// member is an instance initializer. javars models a collection as a host
    /// value rather than a class it could subclass, so this is lowered to what
    /// it computes — the collection, built and then filled by the block, in
    /// which a bare call to one of the collection's methods (and `this.m(…)`)
    /// is a call on it, as the inherited member shadows any outer one (JLS
    /// 6.4.1). `None` for any other anonymous body, which keeps the ordinary
    /// path (and its refusal).
    fn double_brace(&mut self, ty: &str, args: &[Expr], line: u32) -> Result<Option<Expr>, String> {
        let members: &[&str] = match ty {
            "ArrayList" | "LinkedList" | "Vector" | "Stack" | "ArrayDeque" | "PriorityQueue" => &[
                "add",
                "addAll",
                "remove",
                "removeAll",
                "retainAll",
                "clear",
                "contains",
                "containsAll",
                "size",
                "isEmpty",
                "get",
                "set",
                "indexOf",
                "lastIndexOf",
                "sort",
                "removeIf",
                "replaceAll",
                "forEach",
                "iterator",
                "stream",
                "toArray",
                "subList",
                "offer",
                "poll",
                "peek",
                "push",
                "pop",
                "addFirst",
                "addLast",
                "removeFirst",
                "removeLast",
                "getFirst",
                "getLast",
                "element",
                "toString",
                "hashCode",
                "equals",
            ],
            "HashSet" | "LinkedHashSet" | "TreeSet" => &[
                "add",
                "addAll",
                "remove",
                "removeAll",
                "retainAll",
                "clear",
                "contains",
                "containsAll",
                "size",
                "isEmpty",
                "removeIf",
                "forEach",
                "iterator",
                "stream",
                "toArray",
                "first",
                "last",
                "toString",
                "hashCode",
                "equals",
            ],
            "HashMap" | "LinkedHashMap" | "TreeMap" => &[
                "put",
                "putAll",
                "putIfAbsent",
                "remove",
                "clear",
                "get",
                "getOrDefault",
                "containsKey",
                "containsValue",
                "size",
                "isEmpty",
                "keySet",
                "values",
                "entrySet",
                "merge",
                "compute",
                "computeIfAbsent",
                "computeIfPresent",
                "replace",
                "replaceAll",
                "forEach",
                "firstKey",
                "lastKey",
                "toString",
                "hashCode",
                "equals",
            ],
            _ => return Ok(None),
        };
        if self.is_class_name(ty) {
            return Ok(None);
        }
        // Exactly `{ { … } }`: one initializer block and nothing else.
        let open = self.pos;
        if !matches!(self.toks.get(open + 1).map(|t| &t.kind), Some(Tok::LBrace)) {
            return Ok(None);
        }
        let inner_end = block_end(&self.toks, open + 2);
        if !matches!(
            self.toks.get(inner_end + 1).map(|t| &t.kind),
            Some(Tok::RBrace)
        ) {
            return Ok(None);
        }
        const SELF: &str = "#dbl";
        self.double_brace_rewrite(open, members, SELF);
        // javac compiles the initializer to an anonymous class `Encloser$N`,
        // which is what the result's `getClass()` names.
        let binary = self.next_anonymous_name();
        Ok(self
            .double_brace_parse(ty, args, line, SELF)?
            .map(|e| anonymous_named(e, binary, line)))
    }

    /// The binary name the next anonymous class in the innermost enclosing
    /// declaration takes — `Encloser$N`, numbered in source order as `javac`
    /// numbers them.
    fn next_anonymous_name(&mut self) -> String {
        let outer = self.enclosing.last().cloned().unwrap_or_default();
        let n = self
            .local_counts
            .entry((outer.clone(), String::new()))
            .or_insert(0);
        *n += 1;
        format!("{outer}${n}")
    }

    /// Retarget the initializer block's bare calls to the collection's own
    /// methods, and its `this.`, at `self_name`. An insertion moves every later
    /// token, so each pass rescans; a rewritten call follows a `.` and is not
    /// matched again.
    fn double_brace_rewrite(&mut self, open: usize, members: &[&str], self_name: &str) {
        loop {
            let inner_end = block_end(&self.toks, open + 2);
            let next = (open + 2..inner_end).find(|&k| {
                let after_dot = k > 0 && matches!(self.toks[k - 1].kind, Tok::Dot);
                let call = matches!(self.toks.get(k + 1).map(|t| &t.kind), Some(Tok::LParen));
                match &self.toks[k].kind {
                    Tok::Ident(w) if w == "this" => {
                        matches!(self.toks.get(k + 1).map(|t| &t.kind), Some(Tok::Dot))
                    }
                    Tok::Ident(w) => !after_dot && call && members.contains(&w.as_str()),
                    _ => false,
                }
            });
            let Some(k) = next else {
                return;
            };
            if matches!(&self.toks[k].kind, Tok::Ident(w) if w == "this") {
                self.toks[k].kind = Tok::Ident(self_name.to_string());
            } else {
                let mut dot = self.toks[k].clone();
                dot.kind = Tok::Dot;
                let mut recv = self.toks[k].clone();
                recv.kind = Tok::Ident(self_name.to_string());
                self.toks.splice(k..k, [recv, dot]);
            }
        }
    }

    /// Parse the rewritten `{ { … } }` into `((Supplier) () -> { var #dbl =
    /// new T<>(args); …; return #dbl; }).get()`.
    fn double_brace_parse(
        &mut self,
        ty: &str,
        args: &[Expr],
        line: u32,
        self_name: &str,
    ) -> Result<Option<Expr>, String> {
        self.eat(&Tok::LBrace)?;
        self.eat(&Tok::LBrace)?;
        self.scope.push((self_name.to_string(), ty.to_string()));
        let mut body = vec![Stmt::new(
            line,
            StmtKind::Local {
                ty: ty.to_string(),
                targs: Vec::new(),
                wildcard: false,
                super_slots: Vec::new(),
                name: self_name.to_string(),
                init: Some(Expr::NewObject {
                    class: ty.to_string(),
                    args: args.to_vec(),
                    targs: Some(Vec::new()),
                    outer: None,
                    line,
                }),
                is_final: false,
            },
        )];
        body.extend(self.block()?);
        self.eat(&Tok::RBrace)?;
        body.push(Stmt::new(
            line,
            StmtKind::Return(Some(Expr::Var(self_name.to_string()))),
        ));
        self.uses_functional = true;
        Ok(Some(Expr::MethodCall {
            recv: Box::new(Expr::Cast {
                ty: "Supplier".to_string(),
                targs: Vec::new(),
                expr: Box::new(Expr::Lambda {
                    params: Vec::new(),
                    finals: Vec::new(),
                    body: LambdaBody::Block(body),
                    line,
                }),
                line,
            }),
            method: "get".to_string(),
            args: Vec::new(),
            line,
        }))
    }

    /// The lambda an anonymous class body abbreviates, or `None` when the body
    /// is not exactly one method supplying an abstract one.
    fn anonymous_lambda(&mut self, ty: &str, line: u32) -> Result<Option<Expr>, String> {
        self.eat(&Tok::LBrace)?;
        let body_start = self.pos;
        let mut methods = Vec::new();
        while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
            match self.try_any_method(ty)? {
                Some((m, _)) => methods.push(m),
                None => return Ok(None),
            }
        }
        self.eat(&Tok::RBrace)?;
        let Ok([m]) = <[Method; 1]>::try_from(methods) else {
            return Ok(None);
        };
        // `toString`/`equals`/`hashCode` are never the abstract method: what
        // such a body overrides is an *inherited* implementation, so the object
        // is a class. Desugaring one to a lambda made `println(o)` print
        // `<lambda>@e` where Java prints what the override returns.
        if matches!(m.name.as_str(), "toString" | "equals" | "hashCode") {
            return Ok(None);
        }
        // A lambda's `this` is the *enclosing* instance and its name resolves
        // outward, so a body that names its own object — `this`, `super`, or a
        // bare call to the method it is defining (the recursion idiom) — means
        // something else as an anonymous class and has to stay one.
        let body = &self.toks[body_start..self.pos];
        // The method's own declaration (`Type name(`) is in the range too, and
        // is told from a call by the type that precedes it.
        let names_itself = body.iter().enumerate().any(|(i, t)| match &t.kind {
            Tok::Ident(w) if w == "this" || w == "super" => true,
            Tok::Ident(w) => {
                let prev = i.checked_sub(1).map(|p| &body[p].kind);
                *w == m.name
                    && body.get(i + 1).is_some_and(|n| n.kind == Tok::LParen)
                    && !matches!(
                        prev,
                        Some(Tok::Dot | Tok::ColonColon | Tok::Ident(_) | Tok::Gt)
                    )
            }
            _ => false,
        });
        if names_itself {
            return Ok(None);
        }
        self.uses_functional = true;
        Ok(Some(Expr::Lambda {
            params: m.params.iter().map(|p| p.name.clone()).collect(),
            finals: m.params.iter().map(|p| p.is_final).collect(),
            body: LambdaBody::Block(m.body),
            line,
        }))
    }

    /// True when `name` is a class (not an interface) this program can extend:
    /// a declared `class`, `enum`, or `record`, a local class already parsed, or
    /// a modeled throwable.
    fn is_class_name(&self, name: &str) -> bool {
        self.class_names.contains(name)
            || self
                .local_classes
                .iter()
                .any(|c| c.name == name && !c.is_interface)
            || crate::prelude::is_throwable(name)
    }

    /// Lift an anonymous class body to the class javac compiles it to.
    ///
    /// javac's lowering, which javars follows: the class is named
    /// `Encloser$N`, the smallest `N` not yet taken under that encloser
    /// (`T$1`, `T$2`, `T$Inner$1`); it extends the named class or implements
    /// the named interface; its constructor takes the arguments the `new`
    /// supplied and passes them to `super(…)`; and, like a local class, it
    /// captures the enclosing locals its body reads and — in an instance
    /// context — the enclosing instance. The expression is then an ordinary
    /// `new` of that class.
    fn lift_anonymous_class(
        &mut self,
        ty: &str,
        args: Vec<Expr>,
        class_super: bool,
        line: u32,
    ) -> Result<Expr, String> {
        let binary = self.next_anonymous_name();
        let start = self.pos;
        self.eat(&Tok::LBrace)?;
        self.enclosing.push(binary.clone());
        self.enclosing_names.push(binary.clone());
        let outer_static = std::mem::replace(&mut self.in_static, false);
        let mut fields = Vec::new();
        let mut static_fields = Vec::new();
        let mut static_init = Vec::new();
        let mut inst_init = Vec::new();
        let mut methods = Vec::new();
        let body = (|| {
            while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
                if let Some((m, is_static)) = self.try_any_method(&binary)? {
                    if is_static {
                        return Err(format!(
                            "javars: a `static` method in an anonymous class is not modeled (line {})",
                            m.line
                        ));
                    }
                    methods.push(m);
                } else if let Some((fs, is_static)) = self.try_fields()? {
                    if is_static {
                        static_declaration(fs, &mut static_fields, &mut static_init);
                    } else {
                        instance_declaration(fs, &mut fields, &mut inst_init);
                    }
                } else if self.is(&Tok::LBrace) {
                    // An instance initializer: an anonymous class cannot declare
                    // a constructor, so this is where its setup code goes.
                    self.advance();
                    inst_init.extend(self.block()?);
                } else {
                    return Err(format!(
                        "javars: unsupported member in an anonymous `{ty}` (line {})",
                        self.line()
                    ));
                }
            }
            self.eat(&Tok::RBrace)
        })();
        self.in_static = outer_static;
        self.enclosing.pop();
        self.enclosing_names.pop();
        body?;
        // The constructor javac synthesizes: one parameter per argument, passed
        // straight to `super(…)`. Its parameter types are the superclass
        // constructor's, which `program` copies in once every class is parsed.
        let ctors = if args.is_empty() {
            Vec::new()
        } else {
            let params: Vec<Param> = (0..args.len())
                .map(|i| Param {
                    targs: Vec::new(),
                    super_slots: Vec::new(),
                    wildcard: false,
                    ty: "Object".to_string(),
                    name: format!("x{i}"),
                    varargs: false,
                    is_final: false,
                })
                .collect();
            let call = Expr::Call {
                name: "super".to_string(),
                args: params.iter().map(|p| Expr::Var(p.name.clone())).collect(),
                line,
            };
            vec![Ctor {
                params,
                body: vec![Stmt::new(line, StmtKind::Expr(call))],
                line,
                end_line: line,
                implicit: true,
            }]
        };
        let (superclass, interfaces) = match ty {
            "Object" => (None, Vec::new()),
            _ if class_super => (Some(ty.to_string()), Vec::new()),
            _ => (None, vec![ty.to_string()]),
        };
        let mut cl = Class {
            type_params: Vec::new(),
            super_targs: Vec::new(),
            interface_targs: Vec::new(),
            is_sealed: false,
            is_abstract: false,
            permits: Vec::new(),
            name: binary.clone(),
            binary: binary.clone(),
            superclass,
            interfaces,
            is_interface: false,
            is_enum: false,
            is_record: false,
            enum_constants: Vec::new(),
            fields,
            static_fields,
            static_init,
            inst_init,
            ctors,
            methods,
            captures: Vec::new(),
            line,
        };
        if !self.in_static {
            if let Some(outer) = self.enclosing_names.last().cloned() {
                let this0 = Param {
                    targs: Vec::new(),
                    super_slots: Vec::new(),
                    wildcard: false,
                    ty: outer,
                    name: OUTER_THIS.to_string(),
                    varargs: false,
                    is_final: false,
                };
                attach_captures(&mut cl, vec![this0], 0);
            }
        }
        self.capture_locals(&mut cl, start);
        if !args.is_empty() {
            self.anon_supers.push((binary.clone(), ty.to_string()));
        }
        self.local_classes.push(cl);
        Ok(Expr::NewObject {
            class: binary,
            args,
            targs: None,
            outer: None,
            line,
        })
    }

    /// Parse the elements of an array literal `{e, e, ...}` (a trailing comma is
    /// allowed), the cursor sitting just past the opening `{`; consumes the `}`.
    fn array_lit_elems(&mut self) -> Result<Vec<Expr>, String> {
        let mut elems = Vec::new();
        while !self.is(&Tok::RBrace) && !self.is(&Tok::Eof) {
            // A nested `{…}` element is a sub-array literal (`{{1,2},{3,4}}`).
            if self.is(&Tok::LBrace) {
                self.advance();
                let inner = self.array_lit_elems()?;
                elems.push(Expr::ArrayLit {
                    elems: inner,
                    elem_ty: None,
                });
            } else {
                elems.push(self.expression()?);
            }
            if self.is(&Tok::Comma) {
                self.advance();
            } else {
                break;
            }
        }
        self.eat(&Tok::RBrace)?;
        Ok(elems)
    }

    /// Parse a parenthesized, comma-separated argument list `( e, e, ... )`,
    /// the cursor sitting on the opening `(`.
    fn call_args(&mut self) -> Result<Vec<Expr>, String> {
        self.eat(&Tok::LParen)?;
        let mut args = Vec::new();
        if !self.is(&Tok::RParen) {
            loop {
                args.push(self.expression()?);
                if self.is(&Tok::Comma) {
                    self.advance();
                } else {
                    break;
                }
            }
        }
        self.eat(&Tok::RParen)?;
        Ok(args)
    }

    /// Parse `System.out.println(arg)` / `System.out.print(arg)` and the
    /// `System.err` variants (which print to stderr).
    fn system_out(&mut self) -> Result<Expr, String> {
        self.ident()?; // System
        self.eat(&Tok::Dot)?;
        let line = self.line();
        let stream = self.ident()?;
        let system_call = |method: &str, args: Vec<Expr>| Expr::MethodCall {
            recv: Box::new(Expr::Var("System".to_string())),
            method: method.to_string(),
            args,
            line,
        };
        let err = match stream.as_str() {
            "out" => false,
            "err" => true,
            // `System.in` is the console input stream a `Scanner` or an
            // `InputStreamReader` wraps. `#` keeps the host's name for it out
            // of the user's namespace.
            "in" => return Ok(system_call("#in", Vec::new())),
            // The other `System` members javars models — `exit`, `arraycopy`,
            // `currentTimeMillis`, `nanoTime`, `lineSeparator` — are statics.
            _ if self.is(&Tok::LParen) => {
                let args = self.call_args()?;
                return Ok(system_call(&stream, args));
            }
            _ => {
                return Err(format!(
                    "javars: `System.{stream}` is not a member javars models (line {})",
                    self.line()
                ))
            }
        };
        // `System.out` as a value — `PrintStream o = System.out;`,
        // `new PrintWriter(System.out)` — rather than as a `print` receiver.
        let stream_value = system_call(if err { "#err" } else { "#out" }, Vec::new());
        if !self.is(&Tok::Dot) {
            return Ok(stream_value);
        }
        self.eat(&Tok::Dot)?;
        let line = self.line();
        let method = self.ident()?;
        // Every other `PrintStream` member (`write`, `append`, `checkError`,
        // `close`) is an ordinary call on the stream value.
        if !matches!(
            method.as_str(),
            "flush" | "printf" | "format" | "println" | "print"
        ) {
            let args = self.call_args()?;
            return Ok(Expr::MethodCall {
                recv: Box::new(stream_value),
                method,
                args,
                line,
            });
        }
        // `flush()` writes out whatever the stream holds; the host's streams
        // hold nothing a later write would not also flush, but a prompt read
        // back by another process must not wait for the program to end.
        if method == "flush" {
            self.eat(&Tok::LParen)?;
            self.eat(&Tok::RParen)?;
            return Ok(system_call(
                if err { "#flushErr" } else { "#flushOut" },
                Vec::new(),
            ));
        }
        // `printf(fmt, args…)` is `print(String.format(fmt, args…))` — the same
        // formatter, no trailing newline. Desugaring here keeps one formatting
        // implementation instead of two.
        if method == "printf" || method == "format" {
            let args = self.call_args()?;
            return Ok(Expr::Println {
                newline: false,
                err,
                arg: Some(Box::new(Expr::MethodCall {
                    recv: Box::new(Expr::Var("String".to_string())),
                    method: "format".to_string(),
                    args,
                    line,
                })),
            });
        }
        let newline = match method.as_str() {
            "println" => true,
            "print" => false,
            _ => {
                return Err(format!(
                "javars: only `System.{stream}.println`/`print`/`printf` are supported, not `{method}` (line {})",
                self.line()
            ))
            }
        };
        self.eat(&Tok::LParen)?;
        let arg = if self.is(&Tok::RParen) {
            None
        } else {
            Some(Box::new(self.expression()?))
        };
        self.eat(&Tok::RParen)?;
        Ok(Expr::Println { newline, err, arg })
    }

    fn ident(&mut self) -> Result<String, String> {
        match self.advance() {
            Tok::Ident(s) => Ok(s),
            // type keywords double as idents in declaration position
            Tok::Void => Ok("void".into()),
            other => Err(format!(
                "javars: expected an identifier but found {other} on line {}",
                self.line()
            )),
        }
    }
}

/// Map a token to a compound-assignment operator, if it is one.
fn assign_op(t: &Tok) -> Option<AssignOp> {
    Some(match t {
        Tok::Assign => AssignOp::Assign,
        Tok::PlusAssign => AssignOp::Add,
        Tok::MinusAssign => AssignOp::Sub,
        Tok::StarAssign => AssignOp::Mul,
        Tok::SlashAssign => AssignOp::Div,
        Tok::PercentAssign => AssignOp::Mod,
        Tok::AmpAssign => AssignOp::BitAnd,
        Tok::PipeAssign => AssignOp::BitOr,
        Tok::CaretAssign => AssignOp::BitXor,
        Tok::ShlAssign => AssignOp::Shl,
        Tok::ShrAssign => AssignOp::Shr,
        Tok::UshrAssign => AssignOp::Ushr,
        _ => return None,
    })
}

/// Binding power of `instanceof`, which [`Parser::binary`] handles inline
/// because its right-hand side is a type name rather than an expression. Java
/// puts it at the relational level, alongside `<` and `>`.
const BP_RELATIONAL: u8 = 7;

/// Binary operator + its binding power (higher binds tighter).
///
/// The ladder is Java's, loosest first: `||`, `&&`, `|`, `^`, `&`, equality,
/// relational (+ `instanceof`), shift, additive, multiplicative.
fn binop(t: &Tok) -> Option<(BinOp, u8)> {
    Some(match t {
        Tok::OrOr => (BinOp::Or, 1),
        Tok::AndAnd => (BinOp::And, 2),
        Tok::Pipe => (BinOp::BitOr, 3),
        Tok::Caret => (BinOp::BitXor, 4),
        Tok::Amp => (BinOp::BitAnd, 5),
        Tok::EqEq => (BinOp::Eq, 6),
        Tok::NotEq => (BinOp::Ne, 6),
        Tok::Lt => (BinOp::Lt, BP_RELATIONAL),
        Tok::Gt => (BinOp::Gt, BP_RELATIONAL),
        Tok::Le => (BinOp::Le, BP_RELATIONAL),
        Tok::Ge => (BinOp::Ge, BP_RELATIONAL),
        Tok::Shl => (BinOp::Shl, 8),
        Tok::Shr => (BinOp::Shr, 8),
        Tok::Ushr => (BinOp::Ushr, 8),
        Tok::Plus => (BinOp::Add, 9),
        Tok::Minus => (BinOp::Sub, 9),
        Tok::Star => (BinOp::Mul, 10),
        Tok::Slash => (BinOp::Div, 10),
        Tok::Percent => (BinOp::Mod, 10),
        _ => return None,
    })
}

/// The type name a `.class` literal was written on, rebuilt from the expression
/// the selector loop had already parsed.
///
/// `T.class` parses `T` as an identifier and `java.util.List.class` as a chain
/// of field accesses, because nothing before the `class` token says a type is
/// coming — so the name is recovered here rather than predicted.
fn class_lit_name(e: &Expr) -> Option<String> {
    match e {
        Expr::Var(n) => Some(n.clone()),
        Expr::Field { recv, name } => Some(format!("{}.{}", class_lit_name(recv)?, name)),
        _ => None,
    }
}

/// `StrictMath.m` read as `Math.m`, for every member but `sin` and `cos`.
///
/// The JDK's `Math` delegates to `StrictMath` for everything javars models
/// except where HotSpot has an intrinsic, and the intrinsics javars answers
/// from agree with `StrictMath` bit for bit (see `host::static_method`). The
/// two exceptions are `sin` and `cos`, whose `Math` intrinsic is not fdlibm:
/// those keep their own `StrictMath` receiver and are answered by the fdlibm
/// port. Everything else — constants, overload typing, the `Exact` family,
/// method references — then needs no second table.
fn strict_math_alias(e: &Expr, member: &str) -> bool {
    matches!(e, Expr::Var(c) if c == "StrictMath") && !matches!(member, "sin" | "cos")
}

/// Whether `e` is a package qualifier — a field chain rooted at `java` or
/// `javax` (`java.util`) — so a member selected on it names a JDK type.
fn package_rooted(e: &Expr) -> bool {
    match e {
        Expr::Var(v) => v == "java" || v == "javax",
        Expr::Field { recv, .. } => package_rooted(recv),
        _ => false,
    }
}
