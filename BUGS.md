# Known gaps

An honest list of what javars does **not** do yet. Every unsupported construct
is reported as a parse or compile error rather than being run with the wrong
meaning; the handful of places where an *accepted* construct computes something
other than Java are all named under "Modeled with a documented simplification"
at the bottom, and are summarized in the section right after this one.

## Implemented

- **Control flow.** `if`/`else`, `while`, `do`/`while`, C-style `for`, and the
  ternary `cond ? a : b` (right-associative, result typed by branch promotion).
  `switch (x) { case L: … break; default: }` on `int` and `String`, with
  fall-through between groups and grouped labels (`case 1: case 2:`). `break`
  and `continue`, including the labeled forms (`outer: for (…) { break outer; }`)
  — a labeled `break` exits the named loop/`switch`, a labeled `continue` steps
  the named loop. A `for` header takes comma-separated init and update clauses
  (`for (int i = 0, j = n; i < j; i++, j--)`), the init's declarators sharing one
  type on the rule in the next entry. `synchronized (m) { … }` is a statement too: the
  expression is evaluated exactly once, a `null` monitor throws before the
  body, and the monitor is released however the body is left.
- **Definite assignment (JLS 16).** `src/flow.rs` ports `javac`'s
  `Flow.AssignAnalyzer`: one walk per class with a definitely-assigned and a
  definitely-unassigned bit per local and blank `final` field, split into
  when-true/when-false states at conditions (a constant condition, a
  `static final boolean` or a `final` local included, leaves the branch it
  rules out vacuously assigned), joined at `break`/`continue`/`yield`/
  `return` targets, with `try`/`catch`/`finally`, fall-through `switch`
  groups, arrow and pattern `switch`es, lambdas (nothing is definitely
  unassigned inside one) and the second, speculative pass over a loop body
  that turns a reassigned `final` into `might be assigned in loop`. Its
  refusals, in `javac`'s words and at its line: `variable x might not have
  been initialized` (a read, a constructor's end or `return`, the static
  initialization), `… not initialized in the default constructor`,
  `variable x might already have been assigned`, `final parameter x may not
  be assigned`, `multi-catch parameter x may not be assigned`. The same walk
  carries `Attr`'s assignability of finals (`cannot assign a value to final
  variable x`, `… static final variable x`, `auto-closeable resource x may
  not be assigned`), its forward-reference rule (`illegal forward
  reference`, `self-reference in initializer`, inside lambdas and instance
  initializers too), and `Flow.CaptureAnalyzer` (`local variables
  referenced from a lambda expression`/`a guard`/`an inner class must be
  final or effectively final`). The first diagnostic follows `javac`'s
  order: a top-level class's attribution errors, then its flow errors, then
  its capture errors. Within a phase a member class's come ahead of the
  class enclosing it, and a local or anonymous class's interleave by line
  with the method that declares it, which `javac` analyzes it inside. An `assert` runs no code (assertions are disabled) but
  is read as `javac`'s `visitAssert` reads it: its condition and detail under
  the states they would run in, leaving nothing they assign definitely
  assigned. A `final` lambda parameter, and a `final` parameter of the method
  an anonymous class is lowered from, is a final parameter. A local or
  anonymous class is analyzed on its own; the enclosing locals its body names
  are judged at the local class's declaration (instantiated or not) or the
  anonymous class's creation, each at the line of the reference, as `javac`
  reports them.
- **Declarations with more than one declarator.** `int a = 1, b = 2;` in
  statement position, in a `for` init clause, and as an instance or `static`
  field. Declarators run left to right, so a later initializer may read an
  earlier name (`int a = 1, b = a + 1;`), and any of them may be left
  uninitialized (`int a, b = 2, c;`); `final` applies to the whole statement. The
  C-style array suffix binds to its own *declarator*, which is what makes
  `int p[] = {1}, q;` an `int[]` and an `int` rather than two arrays; it is
  accepted on locals, fields, and parameters (`int add(int xs[], int n)`).
  `var a = 1, b = 2;` is rejected, because Java forbids the compound form there.
- **The enhanced `for`** (`for (String s : arr)`, `for (var v : arr)`) over an
  array or a collection — including a `T[][]` row (`for (int[] row : grid)`), an
  empty array, a `List`/`Set`/`keySet()`/`values()`, and labeled
  `break`/`continue`. The iterable expression is evaluated exactly once, and the
  element type drives `/` typing the same way a declared local does. An array
  iterable emits exactly the ops it always did; a collection is snapshotted into
  an array first, which is also what makes the loop safe against a body that
  mutates the collection.
- **The full operator set.** Arithmetic, comparison, and the short-circuiting
  `&&`/`||`, plus the bitwise `&`/`|`/`^`/`~` (which are Java's
  *non-short-circuiting logical* operators on `boolean` operands) and the shifts
  `<<`/`>>`/`>>>`. A shift masks its distance to the **left** operand's width — 5
  bits for `int`, 6 for `long`, so `1 << 33` is `1 << 1` — and only that operand
  is promoted, so `1 << 2L` is still an `int`. `>>>` zero-fills at the operand's
  width. Every compound form (`&=`, `|=`, `^=`, `<<=`, `>>=`, `>>>=`) applies the
  same rules. `>>` lexes as one token, and the generic-argument skippers weigh a
  closer by how many `>` it spells, so `List<List<String>>` still parses.
- **`++`/`--` in value position.** The post-form evaluates to the value the
  target held, the pre-form to the value it takes — on every lvalue Java allows,
  not just a plain local: an array element (`a[i]++`, `++g[r][c]`), an instance
  field (`p.n++`, `++this.n`), and a `static` (`C.total++`). JLS 15.14.2/15.15.1
  define these as `+= 1`/`-= 1` *with* the implicit narrowing cast a compound
  assignment carries, so they share that lowering: `byte b = 127; b++` is -128,
  and the array, index, or receiver is evaluated exactly once
  (`a[idx()]++` calls `idx()` a single time).
- **Assignment as an expression.** `=` and every compound form are
  expressions whose value is the target's value after the store (JLS 15.26), so
  `while ((c = next()) != -1)`, `a = b = 0`, `if (f && (n = 5) > 0)`, and
  `return this.n = v;` all run. Assignment binds loosest and is
  right-associative; the value is read back from the target, so `byte b;
  (b += 120)` yields the narrowed value; and an array, index, or receiver on the
  left is evaluated exactly once (`(a[idx()] = 9)` calls `idx()` once). An
  assignment in statement position keeps the statement lowering unchanged.
- **Unary `+`.** It changes no bits, but it is not a no-op: JLS 5.6.1 applies
  unary numeric promotion, so `+aChar` is an `int`. That is visible wherever the
  static type picks the rendering — `"" + +'A'` is `"65"`, not `"A"` — and in
  overload resolution.
- **Cast expressions** (`(int) d`, `(byte) n`, `(char) 65`, `(Object) x`). Java's
  narrowing primitive conversions are real value changes: floating → integral
  *saturates* (`(int) 1e18` is `Integer.MAX_VALUE`) and truncates toward zero,
  and the integral narrowings are two's-complement — except `(char)`, which is
  *unsigned* 16-bit, so `(char) -1` is 65535. Widening and identity casts emit
  the operand alone, so `(int) i` stays native.
- **Checked reference casts.** `(Cat) animal`, `(Integer) o`, `(Marker) x`,
  `(String) aList`, `(HashMap) aTreeMap` verify the receiver's *runtime* class —
  read from the same `value_class` `instanceof` reads — against the same
  supertype graph `instanceof` walks, and throw `ClassCastException` when it does
  not fit — `class Dog cannot be cast to class Cat`, or Java's full
  module-and-loader wording when both types are JDK ones. A cast throws exactly
  when `instanceof` is false, `Object` and `null` aside.
  A cast may also be applied to a lambda (`(Runnable) () -> go()`, JLS 15.16),
  which gives the lambda its target type.
  `null` casts to anything, `(Object) x` always passes, and
  a cast does not erase what the operand is (`println((Object) dog)` still finds
  `Dog`'s `toString`). The wrapper types javars's value model tells apart
  (`String`, `Integer`, `Double`, `Boolean`, `Number`, `CharSequence`) are checked
  too; the ones it cannot (`int` and `long` are one integer here) are allowed
  rather than guessed at. An array is checked by the type its creation
  recorded, so `(String) anIntArray` throws as Java does, naming `[I`.
- **`char` arithmetic.** A `char` is Java's 16-bit integral type, not a string:
  `"abc".charAt(2) + 1` is 100, `'z' - 'a'` is 25, and `c - '0'` reads a digit.
  It runs as its code point and takes Java's *string conversion* (JLS 5.1.11)
  back to the one-character String at every boundary where Java applies one —
  `println(c)`, `"x" + c`, `String.valueOf`/`format`/`join`, a `String`-method
  argument (`indexOf('l')`, `replace('l', 'L')`). Entering a collection element or
  key it boxes to a real `Character`, as in Java.
  A `char[]` (from `toCharArray()`, a `{'a', 'b'}` literal, or `Arrays.copyOf`)
  holds code points, so its elements do arithmetic and `Arrays.sort` orders them
  numerically, while `Arrays.toString`, `new String(cs)`, and `String.valueOf(cs)`
  still render characters. `Character.toUpperCase`/`toLowerCase` return a `char`
  (Java's one-to-one code-point map, so `ß` is left alone), and the predicates
  take one. `switch` on a `char`, `char` fields/parameters/returns, and the
  conditional's constant rule (`flag ? 'a' : 98` stays a `char`, JLS 15.25) all
  follow.
- **Regular expressions.** `String.split`/`replaceAll`/`replaceFirst`/`matches`
  run real `java.util.regex` patterns on `fancy-regex` (`src/regex.rs`), whose
  backtracking VM is what makes Java's backreferences (`(a)\1`) and lookaround
  (`(?<=a)b`) expressible at all — the linear-time `regex` crate rejects both by
  construction. Java's *defaults* are not the engine's, and every place they
  differ is rewritten rather than documented, because each would otherwise be a
  silently different answer: `\d`/`\w`/`\s`/`\b` are ASCII-only in Java
  (`"١٢٣".replaceAll("\\d", ".")` changes nothing) where the engine's are
  Unicode-aware; `(?i)` folds ASCII only (`"Ä".matches("(?i)ä")` is false), so it
  is expanded into the pattern and the engine's own flag dropped; `.` excludes
  all five of Java's line terminators, not just `\n`; and a default-mode `$` also
  matches *before* a final terminator, so `"abc\n".replaceAll("c$", "X")`
  replaces. `\Q…\E`, `\h`/`\v`/`\R`, `\Z`, `\uHHHH`, and the POSIX `\p{Alpha}`
  names are translated too. On top of the engine, the three methods' specified
  behaviour: `split`'s trailing-empty removal, its leading zero-width-match rule,
  and its `limit`; the `$n`/`${name}` replacement grammar with Java's `\`
  escaping (which is not the `regex` crate's); and `matches`'s whole-region
  anchoring. A malformed pattern raises `java.util.regex.PatternSyntaxException`
  with the JDK's description, index and pattern (`getDescription`/`getIndex`/
  `getPattern`, and the three-line `getMessage`), from a port of
  `Pattern.compile`'s parser in `src/regex_syntax.rs` that stops at the first
  error the JDK reports, its look-behind length study included; a replacement
  naming an absent group raises `IndexOutOfBoundsException`. Both are
  catchable. A `\p{…}` name is checked as `Pattern.family` checks it, against
  the block, script and property names `scripts/GenRegexNames.java` reads
  out of the JDK (`src/regex_names.rs`), so an unknown one is the JDK's
  `Unknown character property name {…}` / `Unknown Unicode property
  {name=<…>, value=<…>}`; `\N{name}` is the character
  `Character.codePointOf` names (`Unknown character name […]` otherwise),
  and the JDK-only categories `L1`, `all` and `LD` match.
- **32-bit `float`.** `float` is Java's 32-bit type, not an alias for `double`:
  `1.0f / 3.0f` is `0.33333334`, `(float) 0.1` is not `0.1`, and `(double) 0.1f`
  is `0.10000000149011612`. fusevm has one floating representation, so a `float`
  is a `double` *kept* at 32-bit precision — the same per-site discipline the
  32-bit `int` wrap uses, one width down. Java rounds a `float` operation **once**
  at 32 bits, and computing it in 64 bits and narrowing afterwards rounds twice
  and can land a ulp away (`16777217.0f * 0.2f` is 3355443.2 rounded once and
  3355443.3 rounded twice), so a `float` operation runs on the host rather than as
  a native op with a narrowing appended — the only Java arithmetic in javars that
  does. Literals, locals, fields, parameters, returns, `float[]` elements,
  compound assignment, and `++`/`--` all carry the width; mixing in a `double`
  promotes the operation and mixing in an `int` does not. `Float.toString` is the
  shortest decimal that round-trips at **32** bits, selected by Java's rule
  (closest to the value, ties to the even last digit — Rust's formatter breaks
  that tie the other way), and it is emitted wherever a statically-`float` value
  crosses into a String. `Float.parseFloat`/`valueOf`/`toString`/`compare`/
  `isNaN`/`isInfinite` and the `Float.MAX_VALUE`/`MIN_VALUE`/`MIN_NORMAL`/`NaN`/
  infinity constants answer at 32 bits too. A `float` literal and
  `Float.parseFloat` round the decimal text *once*, straight to 32 bits:
  through `f64` first, `1.00000017881393432617187499f` lands on the far side of
  the tie and prints `1.0000002` where Java prints `1.0000001`.
- **`toString`'s two-digit widening at the subnormal floor.** `Double.toString`
  and `Float.toString` are not "shortest decimal that round-trips". The
  specification restricts the candidates to the minimal length only when that
  length is at least 2; when the shortest form has a *single* digit the
  candidates are the decimals of length 1 **or 2**, and the one nearest the value
  wins (ties to even). Across the whole normal range the two rules coincide — a
  normal's binary ulp is some sixteen decimal orders below the value, so the
  nearest two-digit decimal is always the one-digit answer with a `0` appended,
  which canonicalizes straight back. At the bottom of the exponent range the
  binary ulp is the size of the value itself and they part: `Double.MIN_VALUE` is
  4.9406…E-324, which `5.0E-324` does round-trip to but `4.9E-324` is nearer, and
  the same for `Float.MIN_VALUE` (`1.4E-45`, not `1.0E-45`) and for every
  subnormal whose shortest form is one digit. Deciding it needs the value's
  *exact* decimal expansion, because `10^exp` is not itself representable down
  there — the arithmetic `v / 10^(exp-1)` underflows to zero.
- **`%f`, `%e` and `%g` round the *shortest* decimal HALF_UP.** Java's
  `Formatter` rounds through `BigDecimal.ROUND_HALF_UP`, so `%e` of 5592405.5 is
  `5.592406e+06` where half-to-even gives `5.592405e+06` — and the digits it
  rounds are the value's shortest round-trip decimal, not its exact binary
  expansion. That is the whole of why `%.2f` of 1.005 is `1.01`: the exact value
  is 1.00499999999999989…, so rounding the expansion answers `1.00`, while the
  digits `1.005` round up. The same source is why `%.20f` of 0.1 is
  `0.10000000000000000000` and not `0.10000000000000000555` — a precision past
  the digits the value has pads with zeros. Scaling by a power of ten before
  rounding would round the tie away before it could be seen, so all three
  conversions take their digits from the same place.
- **Fully-qualified type names.** `java.util.List<String> l`,
  `new java.util.ArrayList<>()`, `static java.lang.String greet(java.lang.String
  who)`, a qualified field type, `catch (java.util.regex.PatternSyntaxException
  e)`, `java.lang.System.out.println(…)`, and the qualified *static call*
  (`java.util.Arrays.sort(x)`) all resolve to the simple name — javars keys every
  type on it, and an `import` line is skipped for the same reason. A package
  segment is recognised by starting lowercase and being followed by another name,
  which is what keeps the identical `outer.next.n = 9` shape an expression.
- **Widening primitive conversion.** Java's assignment and method-invocation
  conversions (JLS 5.2 / 5.3) change the *value*, not only its static type, so
  `double d = 7;` stores 7.0 and prints `7.0`. javars's runtime is dynamically
  typed on the fusevm value model, which means the conversion has to be emitted
  at each site the language performs one, and it is: a local initializer and
  assignment, an instance or `static` field's initializer and assignment, an
  array-element store, a typed (`new double[]{…}`) or untyped (`double[] a =
  {1, 2}`) array literal, a method or constructor argument, a `return`, a
  floating conditional's integral branch (`flag ? 1 : 2.0` is 1.0, JLS 15.25),
  and a lambda whose functional interface returns `float`/`double`. `double`
  emits the native `Op::TruncFloat` — truncation is the identity on a whole
  number, so the conversion costs one op and no builtin call, and unlike the
  `float` path it adds nothing to `--tiers`'s block-JIT-ineligible list.
  `float` rounds to 32-bit precision through the same host cast `(float) x`
  uses, because that is a real value change: `float f = 16777217;` is
  1.6777216E7 where `double d = 16777217;` is 1.6777217E7.
- **A compound assignment narrows back to its target's width.** JLS 15.26.2
  makes `b += 100` on a `byte` mean `b = (byte) (b + 100)`, so it overflows at
  the *target's* width, not at `int`'s: `byte` and `short` sign-extend (`-56`,
  `-32768`), `char` masks to 16 unsigned bits (`65535` + 1 is 0). Applies to
  every compound operator and to `++`/`--`, on a local, a field, a `static`, and
  an array element. The same rule reads `(T)` literally when `T` is integral and
  the right-hand side is floating: `int x = 1; x += 1.5;` is `x = (int)(1 + 1.5)`
  and stores 2, and the cast saturates the way `(int)` does rather than wrapping,
  so `int o = 2147483647; o += 1.0;` stays `2147483647`.
- **The whole integer-literal syntax.** Decimal, hex (`0x1F`), binary
  (`0b1010`), octal (`017`), and `_` digit separators. Hex and binary are read as
  a *bit pattern* at the literal's width, so `0xFFFFFFFF` is the `int` -1 and
  `0xFFFFFFFFFFFFFFFFL` is the `long` -1. The hexadecimal *floating-point* literal
  (`0x1.8p1`, `0x1p-149f`) is read too — see the `Double.parseDouble` entry.
- **A `record`'s derived `hashCode`, and a user `hashCode()` a collection
  reads.** A record now supplies `hashCode()` alongside its accessors,
  `toString` and `equals`, as the `31 * h + componentHash` fold seeded at 0 —
  each component going through its own wrapper's `hashCode(x)`, because
  `Float.hashCode(1.5f)` and `Double.hashCode(1.5)` are different numbers and
  `Long.hashCode` folds its two halves. A boxed `Long` folds even inside the `int`
  range (`Long.valueOf(-1).hashCode()` is 0) and a boxed `Float` hashes as its
  `floatToIntBits`, wherever a box is hashed — `hashCode()`, `Objects.hash`, a
  collection's hash, and a `HashMap`/`HashSet`'s bucket order. The JLS leaves a record's hash
  unspecified beyond "derived from the components", so this reproduces what
  openjdk 26.0.2's `ObjectMethods` bootstrap computes rather than inventing an
  algorithm a program could see disagree.

  A collection's own `hashCode` runs a user element's body where one is
  declared. Like the element *comparisons*, it has to run before the heap borrow
  the collection call takes — the body reads its own fields and may allocate —
  so it is resolved up front, and a collection of `String`s and boxed primitives
  pays nothing for it.
- **Text blocks** (`"""…"""`), with the whole of JLS 3.10.6: the opening
  delimiter must be followed by a line terminator, incidental leading
  whitespace is stripped by the minimum indentation over the non-blank lines
  *and* the closing delimiter's own line when it sits alone, trailing
  whitespace goes from every line, and escapes are processed **last** — so a
  `\n` written in the source is a newline in the value but is not a line the
  stripping sees. The two escapes that exist only here are supported: `\`
  before a line terminator joins the lines, and `\s` is a space that survives
  the stripping. A block whose closing delimiter sits on the line right after
  the opening one is the empty string, not a lone newline.
- **`sealed` / `non-sealed` types and their `permits` clause.** Parsed and
  erased. The restriction is a *compile-time* one: `javac` has already rejected
  every implementation outside the `permits` list, and each permitted subtype
  declares its own `implements`/`extends` edge, so the list adds nothing the
  supertype graph does not already carry. Both remain contextual keywords, so a
  variable named `sealed` or `permits` still parses.
- **Anonymous classes.** A body that is exactly one method of an interface —
  `new Runnable() { public void run() { … } }` — desugars to the lambda it
  abbreviates, so it goes everywhere a lambda goes. Every other body is lifted
  to the class `javac` compiles it to: fields, instance initializers (`{ … }`),
  several methods, an override of `toString`/`equals`/`hashCode`, a
  `new Object() { … }`, and a *class* supertype with constructor arguments
  (`new Shape("sq") { double area() { … } }`, which forwards them to
  `super(…)`). The class is named `Encloser$N` — the next free number under its
  encloser, counting the lambda-shaped ones too, so `getClass().getName()`
  agrees with `javac` — and like a local class it captures the enclosing locals
  its body reads and, in an instance context, the enclosing instance. Fields
  declared in an interface are the implicit `static final` constants JLS 9.3
  makes them (`G.P`, a bare `P` in the interface and in every implementor).
  An anonymous subclass of a JDK collection is lifted the same way, as a
  named subclass of one is (see the collection-subclass entry below); one of
  any other JDK class javars does not model as a class is refused.
- **Nested types named through their enclosers.** `new Outer.Nested()` and
  `Outer.Nested.aStatic()` parse. javars flattens nested types into one
  namespace keyed by the simple name, so a type qualifier names the same class
  the bare form does and is dropped. A nested class also sees its encloser's `static` fields by their
  bare name, which no ancestry walk finds: a nested class is not a subclass of
  the class it sits in, so the enclosers are read off the binary name.
- **Inner (non-`static`) member classes.** An inner class holds its enclosing
  instance the way `javac` lowers it (`this$0`): an unqualified outer field or
  method resolves through it, `Outer.this` names it, and `o.new Inner()` binds
  `o`, a side-effecting qualifier evaluated exactly once. `private` and
  `protected` are accepted on member classes.
- **Annotations.** Dropped at lex time wherever they appear: `@Override`,
  `@SuppressWarnings(…)`, qualified names, and parameter or local annotations.
  An annotation type declaration (`@interface`) is refused by name.
- **`final` on constructor and method parameters.** Parsed and dropped, like
  `final` on a local.
- **The enhanced `for` over a user `Iterable`.** A class implementing
  `Iterable<T>` is walked through its own `iterator()` (`hasNext`/`next`), as
  JLS 14.14.2 specifies.
- **`Comparator`'s combinators.** `naturalOrder`, `reverseOrder`, `comparing`
  (with and without a key comparator), `comparingInt`/`comparingLong`/
  `comparingDouble`, `nullsFirst`/`nullsLast` (a `null` comparator ranking
  every non-null alike, as the JDK's `NullComparator` does), `reversed`,
  `thenComparing` (including the key-and-comparator form),
  `thenComparingInt`/`Long`/`Double`. They are written in Java
  in the prelude, the way the other functional interfaces' defaults are.
  `Collections.reverseOrder()` and `reverseOrder(cmp)` lower to
  `Comparator.reverseOrder()` and `cmp.reversed()`, a `null` argument meaning
  natural order as the JDK specifies.

  `thenComparing` is overloaded in Java on a `Comparator` *and* on a key
  extractor, told apart by the target type — which javars has no pass for. They
  are told apart by **arity** instead, which is exact: a comparator takes two
  arguments and a key extractor one. `Comparator.isKeyExtractor` reads the count
  off the lambda, and is the one thing on that interface no Java body could
  answer. Reaching it needed the compiler to fall through to the host's static
  table when a *host-modeled* class does not declare a static itself, rather
  than erroring — which is also what would let any other prelude type carry a
  host-answered static.

  The four `comparingXxx` statics differ only in the width they promise, which
  javars does not track, so they share one body.
- **`java.util.stream`.** Sources: `Collection.stream()`, `Stream.of`,
  `Stream.empty`/`ofNullable`/`concat`, `Arrays.stream`,
  `IntStream`/`LongStream`/`DoubleStream`'s `of`/`range`/`rangeClosed`/`empty`/
  `concat`, and `iterate` in both arities plus `generate`. The unbounded
  `iterate(seed, next)` and `generate(s)` are pulled one element at a time by
  the terminal, so `next`/`s` run only as often as an element is demanded and a
  `limit` or short-circuiting terminal ends them; `concat` drives its two parts
  the same way, and a `flatMap` pulls its inner stream straight into the rest of
  the pipeline, so a mapper may answer an unbounded stream as it may since
  JDK 10. Intermediate: `filter`, `map`, `flatMap`, `peek`, `limit`, `skip`,
  `takeWhile`, `dropWhile`, `distinct`, `sorted` (natural or with a
  comparator), `mapToInt`/`mapToLong`/`mapToDouble`/`mapToObj`/`boxed`/
  `asLongStream`/`asDoubleStream`.
  Terminal: `toList`, `toArray` (and `toArray(generator)`), `collect`, `count`,
  `forEach`, `sum`, `average`, `min`, `max`, `reduce` (both arities),
  `anyMatch`, `allMatch`, `noneMatch`, `findFirst`, `findAny`. A `double`
  stream's `sum`/`average` use the JDK's compensated (Kahan) summation, so
  `DoubleStream.of(0.1, 0.2, 0.3).sum()` is `0.6`; an `int` stream's `sum`
  wraps at 32 bits and an integral `average` divides a `long` total.
  Collectors: `toList`, `toSet` (de-duplicating through a user `equals`), `joining` (all three arities), `counting`,
  `toMap` (two, three, and four arguments — a repeated key without a merge
  function is the JDK's `IllegalStateException: Duplicate key k (attempted
  merging values a and b)`), `groupingBy` (with a downstream collector and a
  map factory; a key joins a group by the map's own `computeIfAbsent`, so a
  user `equals`, a `TreeMap` comparator and the hash-bin placement all decide as
  in the JDK), `partitioningBy`, `mapping`, `filtering`, `flatMapping`,
  `collectingAndThen`, `summingInt`/`Long`/`Double`,
  `averagingInt`/`Long`/`Double`, `minBy`, `maxBy`, `reducing` (all three
  arities), `toCollection`, and `teeing`.

  Nothing is evaluated until a terminal runs, and the short-circuiting ones stop
  the source — so `l.stream().peek(p).limit(2).toList()` calls `p` twice, not
  once per element, and `anyMatch` stops at the first hit. `distinct` and
  `sorted` are *stateful barriers*: neither can answer for an element without
  having seen every element before it, so the pipeline is evaluated in segments
  split at them, which is why a `peek` before a `sorted` does run for every
  element. `count()` follows JDK 9+: when the source knows its size (a
  collection, an array, `Stream.of`, a range, `String.chars()`) and no stage
  between it and `count()` can drop or add elements (`filter`, `flatMap`,
  `distinct`, `takeWhile`, `dropWhile`), the size is answered without running
  the pipeline, so a `peek` or `map` there never fires; `skip`/`limit` adjust
  that size. `lines()`, `splitAsStream`, `Matcher.results()`, the
  three-argument `iterate`, `StringBuilder.codePoints()` and a non-Latin-1
  `String.codePoints()` report no size and are walked. The stream's *shape* is tracked, because it decides what the
  terminals answer: `IntStream.max()` is an `OptionalInt` and
  `DoubleStream.max()` an `OptionalDouble` where `Stream.max(cmp)` is a plain
  `Optional`. `Arrays.stream(a)` reads its shape off the elements, the element
  type being erased at run time — exact for every array a program can build;
  `Arrays.stream(a, from, to)` streams the slice after
  `Spliterators.checkFromToBounds`' own checks and messages.

  A stream is single-use in Java; javars does not enforce that, and an
  intermediate operation appends to a *copy* of the pipeline, so a program that
  (illegally) reuses one sees the pipeline it built rather than one a later
  stage extended underneath it.
- **`java.util.Optional`.** `of`/`ofNullable`/`empty`, and
  `isPresent`/`isEmpty`/`get`/`orElse`/`orElseGet`/`orElseThrow`/`map`/`filter`/
  `ifPresent`/`ifPresentOrElse`/`equals`/`hashCode`/`toString`. It is a *value*
  for `equals` and a *reference* for `==` — `Optional.of("x").equals(
  Optional.of("x"))` is `true` while `==` between them is `false` — which falls
  out of it being a heap object. `of(null)` is a `NullPointerException` and an
  empty `get()`/`orElseThrow()` is `NoSuchElementException: No value present`,
  both the JDK's.
  `toString`, `equals` and `hashCode` are the JDK's `"Optional[" + value + "]"`,
  `Objects.equals(value, other.value)` and `Objects.hashCode(value)`, so a
  held record or user class renders, compares and hashes through its own
  bodies — `Optional[Emp[name=ann, …]]` from a `groupingBy(…, maxBy(…))`, not
  an identity string.
- **An explicit generic method type argument** (`Optional.<String>empty()`)
  parses and is erased, like every other type-argument group.
- **`Iterator` over a `List` or a `Set`.** `hasNext`, `next` and `remove`,
  reading the source *live* rather than from a snapshot — which is what makes
  `remove()` write through to the collection and, for a `List`, makes a
  structural change underneath the iterator the
  `ConcurrentModificationException` Java raises rather than a silent walk of
  stale elements. `remove()` before any `next()`, or twice in a row, is Java's
  `IllegalStateException`; walking off the end is `NoSuchElementException`.
  `forEachRemaining(action)` is the interface's default body over the same
  `hasNext`/`next`, on every host iterator and inherited by a user class that
  implements `Iterator` without declaring it.
- **Unbound method references on a wrapper class** (`Integer::intValue`,
  `Double::longValue`, `Integer::compareTo`) — `Number`'s six converters,
  `Boolean.booleanValue`, `Character.charValue`, and the `Object` methods a box
  overrides. The set is the one [`crate::host::boxed_method`] serves, because a
  reference that desugared to a call javars cannot make would be a worse error
  than refusing the reference.
- **Static JDK method references with one public arity**: the `Integer`/`Long`/
  `Double`/`Math`/`Character`/`Objects` statics, `Boolean::logicalAnd`/`Or`/`Xor`,
  `Float::parseFloat`, `Integer::decode`, and the `Collections` factories and
  wrappers (`Collections::unmodifiableList` as a `collectingAndThen` finisher,
  `emptyList`, `singletonList`, `nCopies`, `frequency`, `reverse`, …). A member
  public at two arities (`Collections::max`, `Collections::sort`) is refused,
  because only the target type — which javars does not carry — could choose. A
  bound `sb::append` on a `StringBuilder` variable is accepted alongside the
  `String` and collection receivers.
- **`Character` method references typed by the element they map.** The case
  maps (`Character::toUpperCase`/`toLowerCase`/`toTitleCase`), `toChars`,
  `getName`, `getType`, `isDefined`, `isIdeographic` and the surrogate and
  code-point predicates are references too. A method reference handed to a
  stream or collection method takes the same parameter types a lambda there
  does, and a primitive stream's lambdas take its primitive element, so
  `Character::toUpperCase` is the `(int)` overload over `s.chars()` (`[72, 69]`)
  and the `(char)` one over a `Stream<Character>` (`[H, E]`); a reference
  assigned to `Function<Character, Character>` reads the target's type
  arguments the same way. `codePoints().mapToObj(Character::toChars)
  .map(String::new)` is each character's text. The `(char)`-only surrogate
  predicates are accepted over an `IntStream`, which `javac` refuses.
  Measured on openjdk 27.
- **`switch` type patterns and `when` guards.** `case Circle c ->` tests and
  binds the way an `instanceof` pattern does, in both the arrow and the colon
  form, and a `when` guard runs after its label matched — a failed guard is a
  miss like any other, so the next arm is tried. A pattern label is a distinct
  AST node rather than an `instanceof` carrying a placeholder subject, because
  the subject it tests is the `switch`'s own discriminant, which the label has
  no way to name. `when` stays a contextual keyword: `int when = 5;` still
  parses.
- **Record patterns**, in both `instanceof` and `switch`, nested to any depth
  (`o instanceof Line(Pt(int ax, int ay), Pt b)`), with `var` components and
  `when` guards. A record pattern reads its components through the record's
  accessors, which a value of the wrong class does not have — so unlike a plain
  type pattern its bindings are guarded by the type test, and each nested
  component pattern is itself a test that can fail. A component whose type is a
  primitive or `var` always matches, `javac` having already checked it against
  the accessor's declared type. The component list comes from the record's
  fields, which *are* its components in declaration order.
- **`instanceof` type patterns.** `o instanceof String s` tests and binds in
  one step, and the binding carries the pattern's type — so `s.length()`
  resolves as a `String` method and `l / 3` on an `o instanceof Long l` is
  integral division. `List<?>`/`Map<?,?>` type arguments are erased the way
  every other type position's are. The binding is stored unconditionally rather
  than only on the matching branch: Java's flow scoping is a *compile-time*
  rule, and `javac` has already rejected every program that reads the binding
  where the pattern did not match, so there is nothing left to enforce at
  runtime.
- **Standard-library essentials.** `Math.abs`/`max`/`min`/`pow`/`sqrt`/`floor`/
  `ceil`/`round`/`signum`/`floorDiv`/`floorMod`/`toRadians`/`toDegrees`/`rint`/
  `copySign`/`ulp`/`nextUp`/`nextDown`/`nextAfter`/`fma` (with
  Java's int-vs-double overload result typing) and the `Math.PI`/`Math.E`
  constants; the whole exact-arithmetic family —
  `addExact`/`subtractExact`/`multiplyExact`/`divideExact`/`floorDivExact`/
  `ceilDivExact`/`incrementExact`/`decrementExact`/`negateExact`/`absExact`/
  `toIntExact` — and `Math.clamp`, each resolved to the overload the arguments'
  static types select
  — so `Math.addExact(2000000000, 2000000000)` is `ArithmeticException: integer
  overflow` where `Math.addExact(2000000000L, 2000000000L)` is 4000000000, and
  `Math.clamp(0.1f, 0f, 3f)` renders as a `float`. A call whose argument types
  javars cannot infer is refused, naming the method, rather than answered from a
  guessed overload; the `Integer`/`Long`/`Short`/`Byte`/`Double` `MAX_VALUE`/`MIN_VALUE`
  constants plus `Double.NaN` and the infinities; `Integer.parseInt` (with
  radix)/`valueOf`/`toString` (with radix)/`toBinaryString`/`toHexString`/
  `toOctalString`/`compare`/`max`/`min`/`sum`/`signum` and the `Long`
  equivalents; `Double.parseDouble`/`valueOf`/`toString`/`compare`/`isNaN`/
  `isInfinite`; `Boolean.parseBoolean`/`toString`/`compare`; the `Character`
  predicates and case conversions; `Integer`/`Long`/`Double`/`Float`/`Boolean`/
  `Character`'s `hashCode(x)`, each folding at its own width (so
  `Float.hashCode(1.5f)` and `Double.hashCode(1.5)` are different numbers);
  `String.valueOf`/`copyValueOf`/`join`/`format`;
  `StringBuilder.append(char[], int, int)`, which is the one `append` that
  rejects a window outside the array, and `append(CharSequence, int, int)`,
  whose window is checked with `checkFromToIndex`'s `Range [s, e) out of bounds`
  wording; `String.contentEquals` against a builder's text; and
  `Arrays.toString`/`deepToString`/`sort`/`fill`/`equals`/`deepEquals`/
  `mismatch`/`compare`/`copyOf`/`copyOfRange`/`binarySearch`/`hashCode`
  (`equals`/`mismatch` compare elements as `Objects.equals`, two `null` arrays
  are equal, and `compare` uses the element type's own comparison — the
  difference for `byte[]`/`short[]`/`char[]`, -1/0/1 for `int[]`, taken from
  the arrays' static types); `List.of`/`Set.of`/`Map.of`, each
  immutable and each rejecting what the JDK's factory rejects (a repeated
  element or key, a `null`); and `hashCode`/`equals` on all three collections,
  computed by the `AbstractList`/`AbstractSet`/`AbstractMap` rules — the list's
  `31 * h + e` fold, the set's order-independent sum, the map's sum of
  `key ^ value` — so an `ArrayList` and an `Arrays.asList` holding the same
  elements hash alike and a `HashMap` equals a `LinkedHashMap` holding the same
  entries. The comparison is structural wherever Java's `equals` is — nested
  collections, `Objects.equals`, `contains`/`indexOf`/`remove(Object)` with a
  collection argument, and a `List`/`Set` element or `Map` key that is itself a
  collection (`map.get(List.of(1))` finds an `ArrayList` key) — and a `List`
  never equals a `Set`. `String.format` covers `%d %s %S %f
  %e %E %g %G %a %A %b %B %h %H %x %X %o %c %%` and `%n`, all seven flags
  (`-`/`#`/`+`/` `/`0`/`,`/`(`), width, `.precision`, explicit argument
  indexes (`%2$s`), and the relative index `%<s` that re-reads the previous
  specifier's argument; `%a` is `Formatter`'s own hex-float rendering
  (`hexDouble`'s half-even rounding to the precision, and its zero padding
  placed after the `0x`); `%f` rounds
  the value's shortest round-trip decimal HALF_UP, as Java's `Formatter` does.
  The ` ` and `#` flags used to be *parsed and discarded*, so `% d` of 42
  answered `42` where Java answers ` 42` and `%#x` of 255 answered `ff` where
  Java answers `0xff`. The radix conversions read the argument as an unsigned
  bit pattern **at its declared width**, which is a static-type question in a
  value model that keeps every integral in one 64-bit slot: `%x` of the `int`
  -1 is `ffffffff`, of the `long` -1 sixteen `f`s, and of a `byte` -1 just `ff`.
  Zero padding goes between the sign and the digits and inside the `(` flag's
  parentheses, so `% 08d` of 1 is ` 0000001` and `%(08d` of -1 is `(000001)`.
  A flag the conversion does not accept (`%,x`, `%#d`, `%0s`), a pair that
  contradict each other (`%+ d`, `%-05d`), and `-`/`0` without a width (`%-d`)
  are `FormatFlagsConversionMismatchException` / `IllegalFormatFlagsException` /
  `MissingFormatWidthException`, each with Java's own detail message and each
  catchable — they were silently ignored before, so the format string said
  something the program could not have meant and nothing reported it. Each
  conversion is type-checked against its argument's boxed class the way
  `java.util.Formatter` is, so `String.format("%.2f", 3)` raises
  `java.util.IllegalFormatConversionException: f != java.lang.Integer` instead of
  formatting the `int`; a `null` argument prints as `null` under every
  conversion but `%b`. The value model cannot tell an `Integer` from a `Long`
  from a `char`, so the compiler sends each argument's static Java type along
  with the values. An array argument is refused by every numeric and
  character conversion with its class (`%d` of an `int[]` is `d != [I`). A
  lone array argument is the argument list itself only when it is a
  *reference* array (`String.format("%s %s", strArray)`); a lone primitive
  array is one argument, as in Java, so `String.format("%s %s", new int[]{1,
  2})` is `MissingFormatArgumentException` rather than `1 2`. The other four ways a specifier can be wrong raise Java's own
  classes too, all of them `java.util.IllegalFormatException` subclasses and so
  catchable as `IllegalArgumentException`: too few arguments is
  `MissingFormatArgumentException: Format specifier '%,10.2f'` (the specifier
  verbatim), an undefined conversion is `UnknownFormatConversionException:
  Conversion = 'z'`, and a width or precision too large for an `int` is
  `IllegalFormatWidthException` / `IllegalFormatPrecisionException` with Java's
  own `-2147483648` message. Those four were internal `javars:` errors that ended
  the run; two of them were worse than uncatchable, because javars parsed width
  and precision into a `usize` — `%.99999999999f` reached
  `format!("{:.*}", prec + 30, x)` and *panicked* ("Formatting argument out of
  range"), and `%99999999999d` reached the padder and hung. Measured against
  `openjdk 21.0.12`; five records in the frozen corpus.
  `System.out.printf` (and the `System.err` form) is that same formatter with no
  trailing newline. Malformed numeric input faults like `NumberFormatException`;
  an unregistered static method is an error. `System.err.print[ln]` writes to
  stderr.
- **User-defined `static` methods.** `static <ret> name(<params>) { … }` lowers
  to fusevm's native `Op::Call` frame ABI — parameters and locals live in call-
  frame slots, so recursion, mutual recursion, and forward references all work.
  `return <expr>;` returns a value; `void` methods return `null` on fall-off.
  Arity is checked at compile time.
- **`String` instance methods.** `recv.method(args)` dispatches on `String`
  receivers through the host: `length`, `isEmpty`, `charAt`, `substring`,
  `indexOf`, `contains`, `equals`, `equalsIgnoreCase`, `toUpperCase`,
  `toLowerCase`, `trim`, `startsWith`, `endsWith`, `concat`, `replace`,
  `repeat`, `indexOf(t, from)`, `startsWith(p, offset)`, `lastIndexOf`,
  `codePointAt`, `strip`,
  `stripLeading`, `stripTrailing`, `isBlank`, `hashCode`, `intern`,
  `contentEquals`, `toCharArray`, `formatted`, `stripIndent` (ported from
  `String.java`), `translateEscapes` (the JDK's
  escape grammar and its `Invalid escape sequence` message), and the four
  `java.util.regex` methods `split`/`replaceAll`/`replaceFirst`/`matches` (see
  the regular-expression entry below).
  `x.getClass()` evaluates to the runtime class's *binary name*, over which
  `getName` (the name itself) and `getSimpleName` (that name with the package
  and enclosing-class qualifiers dropped, or an array descriptor decoded back to
  `int[]`) are `String` methods.
  `trim`, `strip` and `isBlank` are three different rules and javars keeps them
  apart: `trim` removes everything `<= U+0020`, while `strip`/`isBlank` use
  `Character.isWhitespace`, which excludes the non-breaking spaces `U+00A0`,
  `U+2007`, `U+202F` and `U+0085` and includes the information separators
  `U+001C`–`U+001F`. Neither is Rust's `char::is_whitespace`.
  Every index and length counts UTF-16 code units, as Java's do: an astral
  character is two `char`s to `length`, `charAt`, `substring`, `indexOf`,
  `toCharArray`, `chars()`, `compareTo`, `hashCode`, a `Matcher` position and a
  `%s` width, and `codePointAt`/`codePointBefore`/`codePointCount`/
  `offsetByCodePoints` read the pairs. An unpaired surrogate is a real value:
  `"\ud83d\ude00".substring(0, 1)` is one `char` long, rejoins the character when its
  other half is concatenated, appended or joined back, and is written as `?`
  when it leaves the program (`println`, `getBytes`). The storage model is in
  `src/jstr.rs`: text stays UTF-8 in fusevm's `Value::Str`, an unpaired
  surrogate is held as a stand-in code point from `U+10F800..=U+10FFFF`, and a
  per-string UTF-16 offset index is cached for the strings most recently
  indexed. Measured on `openjdk 21.0.13`.
  `new String(int[] codePoints, offset, count)` builds from code points (a
  surrogate value is that one unit, an invalid one
  `IllegalArgumentException: <value>`), and `Character.isDefined` and the
  `MIN_`/`MAX_` `HIGH_SURROGATE`/`LOW_SURROGATE`/`SURROGATE` constants are
  modeled. Measured on openjdk 27.
  `isDefined` reads the same generated category table as `getType`
  (`src/unicode_tables.rs`, dumped from openjdk 21.0.13), so a character a
  later Unicode version assigns is undefined to javars: over
  `0..=0x10F7FF` javars counts 286,721 defined code points, openjdk 25.0.2
  292,533 and openjdk 27 297,336. `getType` has the same lag.
- **`StringBuilder` and `StringBuffer`.** The mutable character sequence, as a
  host shape rather than a class instance: `append` (every overload, including
  `char[]` and another builder), `appendCodePoint`, `insert`, `delete`,
  `deleteCharAt`, `replace`, `reverse`, `setCharAt`, `charAt`, `substring`,
  `subSequence`, `indexOf`/`lastIndexOf` (with and without a start), `length`,
  `isEmpty`, `setLength`, `capacity`, `ensureCapacity`, `trimToSize`, `repeat`,
  `compareTo`, and `toString`. A builder is a *reference*: passing one to a
  method, storing it in an array or a map, and reading it back all denote the
  one object, and `equals`/`hashCode` stay `Object`'s (two builders holding the
  same text are unequal, exactly as in Java) while `toString` — and therefore
  `println(sb)`, `"" + sb`, `%s`, and a list element — is the contents.
  `capacity()` is modeled rather than delegated to Rust's own allocation,
  because it is observable: the JDK starts at 16 (plus the initial string's
  length), and grows to `2 * old + 2` or the required size, whichever is larger.
  Every bounds failure carries the JDK's own detail message, which is three
  wordings and not one — `Index i out of bounds for length n` for a single
  index, `Range [s, e) out of bounds for length n` for a pair, and
  `String index out of range: n` for `setLength` — and `delete`/`replace` clamp
  their end to the length before the check while `substring` does not, which is
  why `delete(2, 100)` truncates and `substring(1, 9)` throws. `StringBuffer`
  differs only in its class name: a thread is never switched inside one of its
  methods, so the synchronization is unobservable. Indices and lengths count UTF-16 units, as the
  `String` methods' do: an edit that splits a surrogate pair leaves the halves
  unpaired, one that brings two halves together pairs them, and `reverse`
  keeps every pair in order (the JDK's own swap-back), so a reversed
  `low, high` becomes a pair.
  `System.out.println(char[])` writes the characters too — it is a distinct
  `PrintStream` overload, and it was rendering the array handle.
- **A boxed primitive's own methods.** `Number`'s six converters
  (`intValue`/`longValue`/`shortValue`/`byteValue`/`doubleValue`/`floatValue`),
  `Boolean.booleanValue`, `Character.charValue` and `Object.hashCode` answer on
  a boxed receiver. They are checked *before* the `String` table, which is what
  a boxed receiver used to reach after being rendered to text — that table has
  no `intValue`, but it does have `hashCode`, so `Integer.valueOf(300)
  .hashCode()` answered 50547 (the hash of `"300"`) instead of 300. The
  converters narrow the way Java's casts do, and the two receiver kinds differ:
  a `double` saturates at the `int` bounds (`Double.valueOf(1e30).intValue()` is
  `Integer.MAX_VALUE`) where a `long` wraps
  (`Long.valueOf(4294967296L).intValue()` is 0). A user class declaring a method
  of the same name still wins, because its own resolution runs first.
- **Reference arrays.** `new T[n]` (default-valued), `{…}` literals (and
  `new T[]{…}`), get/set indexing (`a[i]`, `a[i] = v`, compound `a[i] += v`,
  `a[i]++`), and `a.length`. Arrays are heap objects (`Value::Obj` handles into a
  host slab in `src/host.rs`), so Java's *reference* semantics hold: pass an array
  to a method, mutate an element, and the caller observes the change. Out-of-range
  indices fault like `ArrayIndexOutOfBoundsException`.
- **Classes and objects.** `class C { fields; C(params){…}; methods }` — instance
  fields, constructors,
  instance methods, `this`, `new C(…)`, field access (`obj.f`, `obj.f = v`), and
  implicit-`this` field/method access. Multiple classes per file, including nested
  `static` classes. Instances are heap objects with reference/aliasing semantics.
- **Instance initialization (JLS 8.6, 8.8.7, 12.5).** Allocation seeds every
  field in the whole chain with its type's default. Each constructor then runs
  the three steps JLS 12.5 fixes, in that order: the **superclass constructor**
  (an explicit `super(…)`, or the implicit `super()` a body that does not open
  with `this(…)`/`super(…)` gets), then **this class's** field initializers and
  bare `{ … }` instance-initializer blocks in textual order, then the
  **constructor body**. `this` is bound throughout, so a block can call an
  instance method and a field initializer can read a field declared above it —
  or an inherited one the superclass constructor just assigned
  (`class A { int x; A() { x = 100; } } class B extends A { int y = x + 1; }`
  gives `y == 101`).

  The step order is observable in both directions. A virtual call made from a
  superclass constructor reaches the subclass's override — and sees the
  subclass's fields still at their **defaults**, because the subclass's
  initializers have not run yet. That is why the initializers are emitted inside
  each constructor rather than at the allocation site: running them all up front
  would show that override the finished values, and would let a subclass
  initializer overwrite what the superclass constructor assigned.

  A class that declares no constructor gets Java's default one, whose body is
  `super()` followed by the same initializers — so a superclass constructor runs
  whether or not the subclass wrote one, and an intermediate class that declares
  no constructor still contributes its `{ … }` blocks at its own point in the
  chain.
- **Explicit constructor invocation.** `super(args)` chains to the superclass
  constructor and `this(args)` delegates to another constructor of the same class
  (the telescoping-constructor shape); the delegate is what runs the `super()`
  chain, so it is never run twice. Both resolve their target by argument type,
  variable-arity constructors included.
- **`java.lang.Object`.** `new Object()` allocates the fieldless root instance,
  with a distinct identity per allocation — so it works as a lock, as a sentinel
  compared with `==`, and as a `HashMap` key or `HashSet` element (two of them
  occupy two slots). The methods a class inherits and does not override answer
  from `Object`: `equals` is reference identity, `getClass().getName()` is
  `java.lang.Object` (`getSimpleName()` is `Object`), and `toString()` is the
  `java.lang.Object@<hash>` form. `Object` is deliberately not in the class table
  — it is also the erasure of every type variable, so a receiver statically typed
  `Object` has to keep dispatching on its runtime value — and a class that
  declares its own `equals`/`toString` always wins over the inherited one.
  `hashCode()` answers on an `Object` (see the `hashCode` entry below for why a
  user class's is still an error).
- **`static` fields and `static { }` blocks.** A `static` field is one cell per
  class, stored in a compiler-minted global (`#static#C#n`), seeded with its
  declared type's default before any user code runs and then initialized — field
  initializers and `static { … }` blocks together, in textual order — ahead of
  `main`. Read and written unqualified inside the declaring class (from `main`,
  a `static` method, an instance method, or a constructor), qualified as `C.n`
  from anywhere, and through an inheriting class (`Sub.n` names the base's cell).
  Plain, compound (`C.n += 3`), and `++`/`--` forms all write the one cell, and
  the field's declared type drives `/`-truncation and the 32-bit `int` wrap the
  same way a local's does. `C.staticMethod(args)` resolves too.
- **`main`'s `args`.** `public static void main(String[] args)` binds `args` to
  the real program arguments — `java Prog.java a b` gives a length-2 `String[]`
  — and to a zero-length array (never `null`) when none are passed. The `String...`
  varargs spelling is accepted, and a `main()` with no parameter is left alone.
- **`record` types.** `record Pt(int x, int y) { … }` — the components become
  final instance fields plus the canonical constructor, one accessor each
  (`p.x()`), a `toString()` in Java's `Pt[x=1, y=2]` form, and a component-wise
  `equals` that compares each component the way JLS 8.10.3 says to — a `float`
  or `double` through `Float.compare`/`Double.compare` (so
  `new D(Double.NaN).equals(new D(Double.NaN))` is `true` and
  `new D(0.0).equals(new D(-0.0))` is `false`, both the opposite of `==`), any
  other primitive with `==`, and a reference through `Objects.equals`, which
  reaches a component class's own body. A compact constructor
  (`Pt { if (…) throw …; }`) runs its validation
  before the fields are assigned. The body may add methods, `static` members, and
  `implements`; anything it declares itself (its own `toString()`, its own
  accessor) wins over the derived member. Records nest inside a class or stand at
  top level, and `record` stays usable as an ordinary identifier.
- **Abstract classes.** `abstract class Shape { abstract double area(); … }` with
  a constructor chained by `super(…)`, concrete methods that call the abstract
  one (resolved to the subclass's override), and dispatch through a variable,
  parameter, or array of the abstract type.
- **Instance-method dispatch.** `recv.method(args)` on a user class dispatches to
  the mangled `Class#method#argc` subroutine over fusevm's `Op::Call` frame ABI
  (`this` in slot 0). When a method is overridden in a subclass, dispatch is
  **virtual** — keyed on the receiver's runtime class via a compile-time chain.
- **`super.member`.** `super.method(args)` is the one call in Java that must
  *not* dispatch on the receiver's runtime class, and javars emits it as a direct
  call to the body resolution finds starting at the **declaring** class's
  superclass. That is what lets an override call the version it overrides
  (`public String toString() { return "C{" + super.toString() + "}"; }`
  terminates instead of recursing), and it walks past a parent that does not
  declare the method to reach the grandparent's body. Overload selection
  (`super.f(2.5)` picking `f(double)` over `f(int)`) and varargs packing
  (`super.vs(xs)` passing an array through unwrapped, `super.vs(1, 2)` packing)
  both happen at the superclass, like any other call. Only that one call site is
  de-virtualized: a `super.m()` whose callee calls an unqualified `n()` still
  reaches the *subclass's* `n`, which is Java's rule. It works from an ordinary
  method, from inside a lambda body (the closure carries `this`), through a
  `super::m` method reference, and from an `enum` constant's body to the enum's
  own method. `super.field` reads and writes the same cell `this.field` does
  (plain, compound, and `++`/`--`), and when no user class up the chain declares
  the member, `super.toString`/`equals`/`hashCode` answer `java.lang.Object`'s.
  `super` outside an instance method, and a member no superclass has, are
  compile errors — `javac` rejects both too.
- **`instanceof` over every shape the value model names.** The runtime type test
  answers a boxed primitive (`Integer`/`Double`/`Boolean` plus `Number`,
  `Comparable`, `Serializable`), a `String` (plus `CharSequence`), an array
  (`Cloneable`, `Serializable`), each modeled collection against both its
  concrete kind and the `java.util` interfaces above it — including the two
  pairs a name match gets wrong, `LinkedHashMap extends HashMap` and
  `LinkedHashSet extends HashSet` where the tree kinds do not — the three list
  views (`List.of`, `Arrays.asList`, `subList`) that are `List`s but not
  `ArrayList`s and disagree with each other on `AbstractList` and
  `Serializable`, `Set.of` which is a `Set` but not a `HashSet` (it reaches
  `AbstractCollection` but not `AbstractSet`, and is not `Cloneable`), a user
  class or interface over its declared graph, and the two
  supertypes `javac` supplies implicitly so the source never mentions them: an
  `enum` is a `java.lang.Enum` (hence `Comparable`) and a `record` a
  `java.lang.Record`. Every non-null reference is an `Object`, and `null` is an
  instance of nothing, including `Object`.

  The JDK half of that graph is a table of *direct* supertypes (`jdk_supers`),
  walked by the same routine that walks the program's own declarations, and the
  reference cast reads it too rather than keeping a second copy of the wrapper
  supertypes. `catch` matching shares the builtin, so a handler claims exactly
  what an `instanceof` of the same type would.
- **Inheritance.** `extends`, `super(…)` constructor chaining, inherited fields
  and methods, method overriding, and `instanceof` (respecting the subclass
  chain). `toString()` overrides are honoured wherever a value renders, whatever
  the receiver's static type: `System.out.println(obj)`, string concatenation
  (`"x = " + obj`, `s += obj`), an explicit `obj.toString()`,
  `String.valueOf(obj)`, `Arrays.toString`/`deepToString`, `String.join`,
  `String.format("%s", obj)` / `"%s".formatted(obj)`, and every element of a
  `List`/`Set`/`Map` at any depth. A subclass that declares none inherits its
  ancestor's body; a class whose chain declares none renders the default
  `Class@hash` form.

  **How concatenation reaches it, when the numeric hook cannot.** fusevm has two
  host-callback shapes and only one of them carries a VM:

  | callback | type | gets a `VM`? |
  | --- | --- | --- |
  | registered builtin | `BuiltinHandler = fn(&mut VM, u8) -> Value` | **yes** |
  | numeric hook | `NumericHook = Arc<dyn Fn(NumOp, &Value, &Value) -> …>` | no |
  | sited numeric hook | `SitedNumericHook`, whose `NumericCall` adds `chunk`/`ip` | no |

  Every rendering surface but one is a builtin, so each can re-enter and run the
  override: `println` is `print_args`, `list.toString()` is `coll_method`,
  `String.valueOf`/`Arrays.toString`/`String.join` are the static dispatch
  builtin, `String.format`/`formatted` are `b_format`. The exception was `"" +
  obj`, which the compiler lowered to `Op::Add`, whose non-numeric operand lands
  in `host::numeric_hook` — three values and no VM. Fixing only the builtin side
  would have made `println(list)` and `println("" + list)` print the same list
  two different ways in one program, so the fix is not to make the hook re-enter
  (it cannot) but to keep concatenation away from it: an operand whose static
  type does not name a user class goes through the `JSTRINGIFY` builtin
  (`Compiler::emit_host_stringified`) instead of `Op::Add`, and the host resolves
  the override by looking `Class#toString#` up in `chunk.sub_entries` and calling
  `run_sub`, walking supertypes for a subclass that declares none.

  Both halves are gated on the program declaring an override at all — the
  compiler's on a whole-program scan, the host's on a chunk-name scan — and the
  compiler additionally skips any operand it has typed as a primitive, a wrapper
  or a `String`, none of which can be a heap handle. A program with no override
  emits byte-identical bytecode: `--disasm` of a 200k-iteration concatenation
  loop is unchanged, and so is its user time (1.01/1.01/1.04 s before,
  1.05/1.00/1.03 s after). With an override declared but only primitives
  concatenated, the bytecode is unchanged too (1.00/1.01/1.00 s).

  Running the override is running user code, with the consequences that implies:
  it may print (rendering happens before stdout is locked, so its output comes
  first), and it may throw (the throwable propagates out of the surface that was
  rendering, and the half-built text is discarded rather than written).
- **Interfaces.** `interface I { void m(); }` with abstract and `default`
  methods, `class C implements I, J`, `interface B extends A`, dispatch through
  an interface-typed variable or parameter (virtual on the runtime class),
  `instanceof I` over the full supertype graph, and interface-typed arrays. A
  `default` method may call an abstract method (resolved to the implementor);
  interfaces are not instantiable.
- **Method overloading by parameter type.** Same-name/same-arity overloads
  differing by parameter type resolve at the call site from the static argument
  types, choosing the most-specific applicable overload (identity < numeric
  widening < reference upcast < boxing; ambiguity is an error). Applies to
  `static` methods, instance methods (with virtual dispatch keyed on the
  statically-chosen signature), and constructors.
- **Varargs (`T... xs`) in a user-declared method, constructor, or instance
  method.** `static int sum(int... xs)` is callable as `sum()`, `sum(1)` and
  `sum(1, 2, 3)`: the trailing arguments are packed into a `T[]` at the call
  site, which is what the body then sees. Resolution follows Java's phase
  ordering — the variable-arity phase runs only after both fixed-arity phases
  find nothing applicable — so a fixed-arity overload always wins at its own
  arity (`f(int, int)` beats `f(int...)` for `f(1, 2)`), and an argument that
  already *is* the array matches the declared `T[]` in the fixed-arity phase and
  passes through unwrapped (`sum(new int[]{1, 2})` is two elements, not one).
  That same rule is why `f(null)` against `f(Object... xs)` passes `null` as the
  whole array — the reading `javac` warns about and then compiles. Against
  `f(Object)` as well, the variable-arity method competes in the fixed-arity
  phase as its array type, and `Object[]` is the more specific, so `f(null)`
  calls `f(Object...)` as `javac` does; a genuine tie is refused as
  `reference to f is ambiguous`. Among two
  variable-arity candidates the more specific element type wins
  (`h(String...)` over `h(Object...)`, including for the zero-argument call);
  mutually-specific ones are ambiguous and select nothing, exactly as `javac`
  reports for `g(int, int...)` against `g(int...)`. All three call sites pack
  identically, so a `T...` declaration means the same thing wherever it sits.
  `main(String... args)` is unaffected: it is the entry point and takes the
  real argument array.
- **`static` methods resolve against the class they are called on.** A qualified
  `C.m(args)` is looked up in `C`'s own declarations first and then up its
  superclass chain, so a subclass's `static` *hides* the one it inherits
  (`Derived.kind()` and `Base.kind()` are different methods) and a same-named
  `static` on an *unrelated* class is never reachable. An unqualified `m(args)`
  prefers the enclosing class's chain and falls back to the program-wide pool,
  which is what lets a nested class call a sibling's helper. Subroutine names
  carry the declaring class too, so two classes may declare the same signature
  without colliding.
- **`List.remove` picks its overload from the argument's static type**, the way
  Java does: an `int`/`short`/`byte`/`char` argument is an *index*
  (`l.remove(1)` drops the second element), and any reference argument — a
  boxed `Integer`, an explicit `Integer.valueOf(x)`, a `String` — is a *value*,
  removing the first element equal to it and answering whether one was found.
  An argument javars cannot type statically keeps the by-index reading.
- **`String.join(sep, iterable)`.** Java's second `join` overload takes an
  `Iterable<CharSequence>`, so a `List` or `Set` argument joins its *elements*
  (`String.join("-", List.of("a", "b"))` is `a-b`); the varargs and array forms
  are the same method.
- **Generics (type-erased).** `class Box<T>`, `class Pair<K, V>`, `<T> T id(T x)`,
  bounded `<T extends Number>` / `<T extends Comparable<T>>`, the diamond
  `new Box<>()`, and library type arguments (`List<String>`, `Map<K, V>`) all
  parse and run with type arguments erased at runtime, exactly like `javac`.
  The type arguments of a declared type are kept beside its erasure for
  static typing, as `javac` keeps them: on a local, a `var` initialized from a
  typed expression, a field, a parameter, a for-each variable and a method's
  return type, they type what a JDK generic member answers (`List<E>.get` is
  `E`, `Map<K, V>.entrySet()` a `Set<Map.Entry<K, V>>`, `Optional<T>.get`,
  `Iterator<E>.next`, a `Stream<T>`'s `filter`/`reduce`/`findFirst`, nested
  arguments included), so `l.get(0) + 1` on a `List<Float>` is the `float`
  addition and `m.get(k) * 2` on a `Map<String, Integer>` wraps at 32 bits. A
  wildcard reads as its upper bound, a type variable as `Object` unless a
  receiver's arguments bind it: a user generic class's members are typed
  through the receiver (`Box<Float>`'s `V get()` is a `Float`, a member a
  superclass declares in its own variables excepted), and a user generic
  method's variables are inferred from its arguments' static types
  (`static <X> X first(List<X>)` on a `List<Float>`), as a JDK factory's are
  (`List.of(0.1f)` is a `List<Float>`) and a diamond's from its constructor
  arguments, and a variable a lambda's result binds from the lambda's body
  (`ap(1, x -> 0.1f)`, `stream().map(x -> 0.1f)`); an explicit `new ArrayList<Float>(…)` and a generic cast
  (`(List<Float>) o`) carry theirs. They also
  type a lambda: assigned to `Function<Integer, Integer>` (as a local, field,
  argument, or `return` value) its parameter and result are `Integer`, and
  passed to a JDK generic method (`List<Integer>.replaceAll`, `Map.merge`,
  `Stream.filter`, `Optional.ifPresent`, …) its parameters take the
  receiver's element types.
- **Exceptions.** `throw <expr>;`, `try`/`catch`/`finally`, multiple `catch`
  arms (first matching type wins) including the multi-catch `catch (A | B e)`
  (whose alternatives are tested in order against the throwable's class, and
  whose parameter is typed as their nearest common superclass, JLS 14.20), and a
  `throws` clause (parsed and discarded —
  javars has no checked-exception analysis). The thrown object unwinds real
  fusevm call frames: a `throw` several methods deep lands in the caller's
  handler, and a `finally` runs on both the normal and the exceptional path. The
  `java.lang` throwable hierarchy from `Throwable` down through `Exception`/
  `RuntimeException` to `IllegalArgumentException`, `NumberFormatException`,
  `IllegalStateException`, `ArithmeticException`, `NullPointerException`,
  `ClassCastException`, `UnsupportedOperationException`,
  `NegativeArraySizeException`, and the `IndexOutOfBounds` pair is supplied as an
  implicit prelude (`src/prelude.rs`), so `catch (Exception e)` matches a thrown
  `NumberFormatException`, `e.getMessage()` works, and `System.out.println(e)`
  prints `java.lang.Foo: message`. A user class may `extend` any of them, and a
  user subclass reports *its own* runtime class everywhere Java does:
  `class MyEx extends RuntimeException` nested in `T` renders `T$MyEx: b` from
  `toString()`, from `"" + e`, from `println(e)`, and from the uncaught report.
  Two separate defects used to break exactly that case. The prelude was injected
  only for a program that wrote `throw`/`try`/`new <throwable>`, so a program
  that merely *subclassed* one got no `Throwable` at all — the `extends` dangled
  silently and `e.getMessage()` was "class `MyEx` has no method `getMessage`".
  And each prelude class carried its own `toString()` with the qualified name
  written into a string literal, so once the prelude was present a user subclass
  inherited `RuntimeException`'s and rendered `java.lang.RuntimeException: b`.
  There is now one `toString()`, on `Throwable`, reading
  `this.getClass().getName()` the way Java's own does; the uncaught report asks
  `qualified_or_binary` rather than `qualified_throwable`, which had answered
  `None` for a user class and printed the simple name `MyEx`.
  `getLocalizedMessage()` is supplied alongside `getMessage()`. Four records in
  the frozen corpus. An
  exception no handler claims reports Java's `Exception in thread "main" …` line
  on stderr and exits non-zero — the same exit status (1) Java uses, with the
  line prefixed `javars: ` and no `at T.main(T.java:1)` frame after it, because
  javars keeps no call-site table to unwind. A `Caused by: ` line follows for
  each cause in the chain, as `printStackTrace` writes them. Verified one probe against
  `openjdk 21.0.12`: both print `x` to stdout and exit 1, and stdout is
  identical.
- **Runtime faults are catchable exceptions.** javars's own faults raise the
  throwable Java raises, carrying Java's exact detail message, so they are
  caught, typed, and re-thrown like any other: an out-of-range array index
  (`ArrayIndexOutOfBoundsException: Index 5 out of bounds for length 3`), a null
  array/receiver (`NullPointerException`), `Integer.parseInt`/`valueOf`/
  `Long.parseLong` on malformed, whitespace-padded, out-of-range, or bad-radix
  input (`NumberFormatException: For input string: "abc"`, `… under radix 16`),
  integral `/ 0` and `% 0` (`ArithmeticException: / by zero`), a negative array
  size (`NegativeArraySizeException: -1`), `String.charAt`/`substring` out of
  range (`StringIndexOutOfBoundsException: Range [2, 9) out of bounds for length
  3`), and `String.repeat` with a negative count (`IllegalArgumentException:
  count is negative: -1`). A `null` *argument* faults where Java faults, rather
  than being coerced to the empty string and answered: the ten `String` methods
  that dereference their argument (`compareTo`, `compareToIgnoreCase`,
  `contains`, `indexOf`, `startsWith`, `endsWith`, `concat`, `split`, `replace`,
  and `String.join`'s delimiter) raise `NullPointerException` with the JDK's own
  wording, while `equals` and `equalsIgnoreCase` still answer `false` and a null
  `String.join` *element* still renders `null`, because those are specified not
  to throw. `"abc".compareTo(null)` used to answer 3, `startsWith(null)` `true`,
  and `split(null)` the whole string — a wrong answer where Java throws, with
  nothing marking it. `x.compareTo(null)` on a box names the box's own parameter
  (`anotherInteger`, `anotherDouble`, `anotherCharacter`, `anotherLong`, `b`),
  measured one type at a time rather than sharing one wording. The integral
  parsers separate a null from an empty string — `Integer.parseInt(null)`,
  `Long.parseLong(null)` and `Integer.valueOf(null)` are `NumberFormatException:
  Cannot parse null string`, not `For input string: ""` — and the *floating*
  parsers differ in class, not merely in text: `Double.parseDouble(null)` and
  `Float.parseFloat(null)` are a `NullPointerException`, because
  `FloatingDecimal.readJavaFormatString` has no null check and the dereference is
  what fails. A `catch (NumberFormatException e)` therefore does not catch them,
  and javars used to send them there. `Integer.valueOf(null)` did not fault at
  all: it read `null` as the `int` overload and answered 0. All measured against
  `openjdk 21.0.12`. A fault raised inside a called method unwinds to the
  caller's handler like a `throw`; one no handler claims still prints Java's
  uncaught line and exits non-zero. The `/ 0` check is emitted inline (`Dup`,
  compare, branch) and is skipped entirely for a literal non-zero divisor, so
  constant-divisor loops keep the bare native op pair and stay JIT-traceable.
- **A jump out of a `try` runs its `finally` first.** `return`, `break`,
  `continue`, and their labeled forms emit every cleanup block they leave,
  innermost first, before taking the jump — including a `break`/`continue` that
  crosses several `try`s inside the targeted loop. The returned value is fixed
  before the cleanup runs (a `finally` that reassigns the variable cannot change
  it), and a `return` inside a `finally` replaces the pending one, both like
  Java. An exception raised inside a `catch` arm also runs the `finally` on its
  way out to the enclosing handler. An exception the cleanup block itself raises on such a
  jump goes to the handler *enclosing* the statement, never to the statement's
  own `catch` arms (JLS 14.20.2), exactly as on the other two paths.
- **Try-with-resources.** `try (T r = e; U s = f) { … }` — with or without
  `catch`/`finally` arms, and the Java 9 bare-name form `try (existing)`.
  Desugared into the nested `try`/`finally` shape Java specifies it as, so
  resources close in reverse declaration order, close before any `catch`/
  `finally` of the outer statement runs, and close on the exceptional path and on
  a `return` out of the block. A `close()` that throws while the body's exception is
  already propagating is recorded on it with `addSuppressed` (JLS 14.20.3.1)
  rather than replacing it; one that throws after a normal completion is the
  exception the statement completes with. `close()` is called on the declared type through
  ordinary dispatch; javars has no `java.lang.AutoCloseable`, so implementing it
  is optional (an unknown interface name is inert).
- **`enum` types.** `enum Color { RED, GREEN, BLUE }`, with or without a body of
  its own (`; int rank() { … }`), `implements I`, and an empty constant list.
  Each constant is a singleton instance built before `main` runs and held in a
  compiler-minted global, so `Color.RED == Color.RED` is reference identity,
  `instanceof` works, and an enum-typed array or parameter is an ordinary
  reference. `name()`, `ordinal()`, `toString()` (defaulting to `name()`), and
  `equals` are synthesized unless the body declares them; `values()` returns a
  fresh array in declaration order and `valueOf(s)` raises Java's
  `IllegalArgumentException: No enum constant Color.PINK` on a miss.
  `switch (c) { case RED: … }` takes the unqualified label, and a bare constant
  name resolves inside the enum's own body (`this == MUL`), as do unqualified
  `values()`/`valueOf(s)`; a `static` method the enum declares is callable as
  `Color.m()`.
- **Enum constants with state and bodies.** `EARTH(5.97e24)` runs the enum's own
  constructor with those arguments, so each constant keeps its own field values.
  A constant with a body (`PLUS { int apply(int a, int b) { … } }`) is compiled
  to a real synthetic subclass of the enum, which is exactly what Java specifies
  it as — so its overrides are reached by the ordinary runtime-class virtual
  dispatch, an `abstract` method on the enum resolves to the per-constant body,
  and a constant that declares no override inherits the enum's own. Its body
  is an anonymous class, so after the enum's constructor runs, the body's own
  field initializers and `{ … }` instance-initializer blocks run, in textual
  order (JLS 15.9.5.1).
- **Lambdas and functional interfaces.** `() -> e`, `x -> e`, `(a, b) -> { … }`,
  and explicitly-typed `(int a, String b) -> …`. A lambda outlives the frame it
  was written in, so it compiles to a heap closure (`HostObj::Closure`) carrying
  a **by-value snapshot** of the enclosing locals plus `this`; the body is an
  ordinary subroutine invoked in its own fusevm call frame. Java only lets a
  lambda read effectively-final locals, so the snapshot is observationally
  exact — and it is what gives the enhanced `for` Java's per-iteration capture.
  The target is **any interface with exactly one abstract method**, which is
  Java's own rule, so a user-declared `interface Calc { int of(int a); }` needs
  no registration; `Runnable`, `Callable`, `Supplier`, `Consumer`/`BiConsumer`,
  `Function`/`BiFunction`, `UnaryOperator`/`BinaryOperator`,
  `Predicate`/`BiPredicate`, `Comparator`, and the `Int*`/`To*Function` shapes
  are supplied the same way, as one-method interfaces in `src/prelude.rs`. A
  variable of a functional-interface type may hold a lambda *or* a class
  instance: the runtime-class dispatch chain gains an arm for the closure, so
  both work through the same call site. The interface's declared parameter
  types travel into the body (from a local's declared type, a parameter type, or
  a method's return type), so `Calc c = (a, b) -> a / b;` truncates and
  `(a, b) -> a * b` wraps at 32 bits exactly where `int` says it should. `return`
  inside a lambda returns from the *lambda*; `break`/`continue`, `try`/`finally`,
  and a `throw` all work inside one, and an exception it raises unwinds to the
  caller's handler.
- **The functional interfaces' `default` and `static` members.**
  `Function.andThen`/`compose`/`identity`, `BiFunction.andThen`,
  `Predicate.and`/`negate`/`or`/`not`, the `BiPredicate` and `IntPredicate`
  forms of the same three, `Consumer.andThen`/`BiConsumer.andThen`/
  `IntConsumer.andThen`, `UnaryOperator.identity`,
  `IntUnaryOperator.compose`/`andThen`/`identity`,
  `BinaryOperator.minBy`/`maxBy`, and `Comparator.reversed`/`thenComparing`.
  Each is the JDK's own body, written in Java in `src/prelude.rs` and compiled
  through the paths a user's own `default` method already used — no builtin.
  Reaching one on a *lambda* receiver is the half that needed work: a closure's
  runtime class matches no concrete-class arm of the dispatch chain, so the
  interface's own body is emitted as its arm (and as the whole call when no
  class implements the interface at all). The JDK's leading
  `Objects.requireNonNull(after)` is the one thing dropped — it would pull the
  entire throwable prelude into every program that writes a lambda — so
  composing with `null` raises the same `NullPointerException` at the composed
  function's first call rather than at composition.
- **Method references.** `String::length` and `Integer::parseInt` (unbound
  receiver / stdlib static), `Point::area` (unbound instance), `obj::method` and
  `this::method` (bound — the receiver is captured; a `String` or collection
  receiver, or a string literal such as `"*"::repeat`, names the same JDK
  instance methods the unbound forms do), `Point::new`,
  `ArrayList::new`/`HashMap::new`/`StringBuilder::new`/`String::new` (a
  modeled stdlib type's constructor: the synthesized lambda takes one
  parameter and calls the no-argument constructor when it reads `null`, which
  is what a `Supplier` call leaves it, and the one-argument constructor
  otherwise — so a `Function` handed an actual `null` gets an empty object
  where Java's constructor would throw), `Object::new` (a `Supplier` only),
  `StringBuilder::append`/`reverse` (an unbound builder method),
  `String[]::new`/`int[][]::new` (an array constructor, the generator
  `toArray` takes), `List::stream`/`Set::size`/`Map.Entry::getKey` (an
  unbound collection method), and `System.out::println`. Java infers the reference's arity from its *target*
  type; javars has no target-typing pass, so the arity comes from the referenced
  member's own declaration — which resolves every unambiguous form and rejects
  an overloaded name with a diagnostic rather than guessing an overload.
- **`final` on a local, a parameter, or an enhanced-`for` variable.** Parsed and dropped: it
  constrains reassignment, which `javac` has already checked.
- **`java.util` collections.** `List`/`ArrayList`/`LinkedList`,
  `Map`/`HashMap`/`LinkedHashMap`/`TreeMap`, `Set`/`HashSet`/`LinkedHashSet`/
  `TreeSet`, the copy constructors (`new ArrayList<>(other)`), `Arrays.asList`,
  `List.of`/`Set.of`, and `Collections.sort`/`reverse`/`max`/`min`/`shuffle`/
  `frequency`/`swap`/`copy`/`binarySearch`/`disjoint`/`rotate`/`fill`/
  `indexOfSubList`/`lastIndexOfSubList` (`max`, `min` and `binarySearch` with
  no comparator order by the elements' own `compareTo`, as `sort` does; the
  `set`-based ones refuse an immutable list exactly when the JDK's `set` would
  run, and leave a `subList` view valid). Collections
  are heap objects like arrays and instances, so passing one to a method and
  mutating it is visible to the caller. The enhanced `for` iterates them (the
  compiler routes a non-array iterable through a snapshot builtin, so an array
  loop still emits exactly the ops it did before), `keySet()`/`values()` produce
  the map's keys and values in the map's own order (as *copies*, not views — see
  "Runs wrong rather than being rejected"), and `sort`/`forEach` take a lambda.
  **`HashMap`/`HashSet` iterate in Java's real bucket order**, not insertion
  order: Java indexes a power-of-two table with `(capacity - 1) & (h ^ (h >>> 16))`,
  appends within a bucket, and preserves relative order across a resize, so the
  order is a stable sort of the insertion sequence by bucket index — reproduced
  exactly, and checked against OpenJDK for `String` and `Integer` keys including
  across the resize at 13 entries. A key that hashes through a body or its
  contents — a `record`, a class declaring `hashCode()`, a `List`/`Set`/`Map`,
  a `Map.Entry` — is hashed once as it is inserted, which is when `HashMap`
  calls `hashCode()`, so it lands in its real bucket too; only a key whose hash
  is the JVM identity hash keeps insertion order, Java's being unreproducible.
  The table itself is sized the way the JDK sizes it over the container's
  history: `new HashMap<>(n)`/`new HashSet<>(n)` start at `tableSizeFor(n)`
  (a negative `n` is the JDK's `Illegal initial capacity`), a copy constructor
  pre-sizes (`HashSet(c)` to `ceil(max(c.size(), 12) / 0.75)`), `putAll` into an
  empty map pre-sizes, nothing ever shrinks it, `put`/`add` resize after the
  insertion that crosses the threshold while `computeIfAbsent`/`compute`/`merge`
  resize before the next call once it is crossed, and a bin crowded to the
  treeify threshold doubles a table below 64. A bin that actually treeifies (a
  table of 64+) is not modeled. `LinkedHashMap`/`LinkedHashSet` keep insertion
  order and `TreeMap`/`TreeSet` sort, each because Java does, not by default.
  A `TreeMap` navigates by key — `firstKey`/`lastKey`, `floorKey`/`ceilingKey`/
  `lowerKey`/`higherKey`, the matching `…Entry` forms and
  `pollFirstEntry`/`pollLastEntry` — and a `TreeSet` by element (`first`/`last`,
  `floor`/`ceiling`/`lower`/`higher`, `pollFirst`/`pollLast`), each with the JDK's
  empty-collection split (`firstKey`/`first` throw `NoSuchElementException`,
  everything else answers `null`) and its `null`-probe `NullPointerException`.
  Without a comparator a `null` key is refused everywhere it would be compared
  — `put`, `get`, `containsKey`, `remove`, the `compute`/`merge` family, `add`,
  `contains`, and a copy constructor — even on an empty map, and an
  `addAll`/`putAll` keeps the elements ahead of the `null` before it throws.
  An `…Entry` answer is an immutable snapshot pair, as Java's is, whose class
  is `java.util.KeyValueHolder` rather than Java's
  `java.util.AbstractMap$SimpleImmutableEntry`. The range views (`headMap`,
  `tailMap`, `subSet`, `descendingMap`, …) are not implemented.
  `PriorityQueue` is the JDK's binary heap, laid out by its own `siftUp`/
  `siftDown`/`heapify`, so `toString` and iteration show the heap array's order
  rather than a sorted one; every constructor (capacity, comparator, a
  collection — a `PriorityQueue` seed hands over its comparator — or both) runs,
  as do `add`/`offer`/`poll`/`peek`/`element`/`remove`/`removeIf`/`contains`,
  `comparator()` (`null` for natural order), and an iterator whose `remove()`
  follows `PriorityQueue.Itr`, including the elements it defers to the end of
  the walk. `List.listIterator` walks both ways and writes at its cursor.
  `descendingIterator()` on a `LinkedList`, `ArrayDeque` or `TreeSet` walks from
  the end, and its `remove()` deletes the element it returned.
  `Collection.toArray()`/`toArray(T[])`/`toArray(generator)` follow
  `AbstractCollection`: a long-enough array is filled in place and
  `null`-terminated. `remove(int)` is by index only on a `List` static type; on
  a `Collection`/`Queue`/`Deque` it removes the element, since those declare
  no index overload.
  `Arrays.asList` is fixed-size and `List.of`/`Set.of` immutable, so a structural
  write to any of them throws `UnsupportedOperationException` exactly as Java's
  does — including `Set.of(1).remove(9)`, which Java refuses before deciding the
  removal would have changed nothing — and an out-of-range `get` throws
  `IndexOutOfBoundsException` with Java's message. `Set.of` is also the one
  set-building factory that *rejects* a repeat instead of dropping it:
  `Set.of(1, 2, 1)` is `IllegalArgumentException: duplicate element: 1`, naming
  the element through its `toString`, where `new HashSet<>(…)` would have
  answered a two-element set. Silently de-duplicating turned a program Java
  refuses to run into one that ran and answered.
- **A collection's membership test calls the element's own `equals()`.**
  `contains`/`indexOf`/`lastIndexOf`/`remove(Object)`/`List.equals`, `Set`
  de-duplication (`add`, `addAll`, `Set.of`, `new HashSet<>(seq)`), and
  `Map.get`/`getOrDefault`/`containsKey`/`containsValue`/`put`/`putIfAbsent`/
  `remove` all compare through the class's own body, at every depth of a
  `subList` view, so `list.contains(new R(1))` on a `record` is `true` and a
  `HashSet` of two equal records has size 1.

  The receiver is the *query*, not the element, because that is the direction
  the JDK calls in — `ArrayList.indexOf(o)` runs `o.equals(element)`,
  `HashMap.getNode` runs `key.equals(storedKey)` — so an asymmetric `equals`
  answers here exactly as it does there. The scan stops at the first hit, in the
  direction the calling method scans, so a body with a side effect runs the same
  number of times on both sides. A throwable it raises propagates out of the
  collection call rather than being swallowed into a verdict.

  Mechanically this is the [`JSTRINGIFY`] shape: a body needs `&mut VM` and no
  outstanding borrow of the heap slab, so `host::eq_plan` resolves the
  comparisons *before* the borrow the call takes and the borrowed section reads
  a plain index. A program that declares no `equals` anywhere never builds a
  plan and keeps the code path it always had.

  Two boundaries are deliberate rather than missing:

  * **A hash container asks for a `hashCode` too.** `HashMap`/`HashSet` find an
    element only when its hash puts it in the bucket being searched, so a class
    that overrides `equals` and leaves `hashCode` alone is not found by *Java*
    either — the two instances get distinct JVM identity hashes and never meet.
    javars cannot compute a JVM identity hash, so the declaration is the signal:
    a class declaring `hashCode`, or a `record`/`enum`, is trusted; anything
    else keeps the identity comparison Java effectively performs. An
    `ArrayList` hashes nothing and so asks this of nobody. A class whose
    `hashCode` contradicts its `equals` is where the two models part, and that
    program has no defined answer in Java either.
  * **`TreeSet`/`TreeMap` locate by their order, not `equals`.** A sorted
    collection constructed with a `Comparator` (a lambda, a `Comparator`
    factory, `String.CASE_INSENSITIVE_ORDER`, or an object of a class
    implementing `Comparator`) is stored in that comparator's order, and one
    holding user objects that declare `compareTo` is stored in theirs. A key
    the order calls equal to one already present *is* that key, as in Java:
    `add` answers `false`, `put` keeps the first key and replaces its value,
    and `get`/`contains`/`remove` find it. Two shapes still differ:
    `new TreeSet<>(aSortedSet)` and `new TreeMap<>(aSortedMap)` start in
    natural order rather than inheriting the source's comparator (Java picks
    that overload by the argument's *static* type, which the host does not
    see), and a `PriorityQueue` seeded from a comparator-ordered `TreeSet`
    heapifies by natural order rather than by the set's comparator.

  One shape is a real divergence rather than a boundary: an `equals` that
  *structurally modifies the collection being searched*. javars resolves the
  position against a snapshot and then indexes the live list, so an insertion
  the body made **before** that position shifts it —
  `list.remove(new M(2))` where `M.equals` prepends answers `true` and a
  three-element list on `openjdk 21.0.12`'s `false` and four. A body that
  *appends* agrees exactly (frozen in the corpus). Java is scanning a live array
  and javars a snapshot, and neither answer is specified; the program is one
  `ConcurrentModificationException` short of being well defined in either.
- **`List.subList(from, to)` is a real view, not a copy.** It owns no elements:
  every read and write goes to its window of the backing list, so the aliasing
  works in *both* directions — `list.set(i, v)` shows through the view, and
  `view.set(i, v)` shows in the list. Structural changes made *through* the view
  land in the backing list too (`view.add`/`remove`/`clear` grow, shrink and
  splice the parent), and a `subList` of a `subList` composes offsets down to
  the same backing list rather than snapshotting. A structural modification of
  the backing list made *behind* a view — including `Collections.sort`, which
  bumps `modCount` without changing the length — invalidates it, while
  `Collections.reverse`/`shuffle`/`rotate`/`fill`, which write with `set`, do
  not; and the next
  operation on it (or rendering it) throws `ConcurrentModificationException`,
  exactly as Java's `checkForComodification` does. Bounds match Java's two
  distinct failures: an endpoint outside the list is an
  `IndexOutOfBoundsException` naming the offending index, a reversed range is an
  `IllegalArgumentException`. `ConcurrentModificationException` joins the
  modeled throwable hierarchy, so it can be named in a `catch` clause and prints
  as `java.util.ConcurrentModificationException`.
- **`var` type inference.** A `var` local records the *type* it infers, not just
  the value: `var i = 7; i / 2` truncates, `var big = 100000; big * big` wraps at
  32 bits, `var p = new Pt(9, 4); p.sum()` dispatches, and `for (var v : arr)`
  takes the array's element type (which `new int[]{…}` and `new int[][]{…}` carry
  along for exactly this reason). `var` in a C-style `for` init, over a jagged
  array, and over a collection all work.
- **`long` literals.** An `L`-suffixed literal is typed `long` and so is exempt
  from the 32-bit `int` wrap — `3000000000L + 3000000000L` is `6000000000`, not
  `1705032704`.
- **Arrow `switch`, as an expression and as a statement.**
  `int r = switch (x) { case 1, 2 -> 10; default -> { … yield v; } };` and the
  statement form `switch (x) { case 1 -> …; default -> …; }`, which is the same
  construct with its value discarded — one parser, one lowering. Arms do not
  fall through and exactly one runs, so it lowers to a `?:`-style chain rather
  than the classic form's laid-out group bodies: multi-label arms
  (`case A, B ->`), an `enum` discriminant with unqualified labels, a `String`
  or `int` discriminant, a `default` written anywhere among the arms (it is laid
  out last, so an arm after it still matches), a `throw` arm, and a block arm
  whose `yield` supplies the value — running any `finally` it leaves on the way
  out, exactly as `return` does. `yield` is a keyword only inside an arm body,
  so a variable or method named `yield` still works. A switch *expression* also
  accepts the classic `case X:` arm — every such arm must complete with `yield`
  or `throw`, so only an empty one falls through, and that just groups its labels
  onto the next arm. The classic colon form as a *statement*, with its
  fall-through, is untouched.
  The expression's type follows JLS 15.28.1: assigned to a target (a
  declared local, a `return`, an argument) each result expression converts to
  that target on its own, so `double d = switch … { case 1 -> 7; … }` is 7.0
  while `Object o = switch … { case 2 -> 7; default -> 2.5; }` holds the
  `Integer` 7; standalone (`var`, an operand, a concatenation) numeric arms
  promote, so one `double` arm makes `7` print as `7.0`. A result whose type
  javars cannot see where the switch begins (a `yield` of a local declared
  inside the arm) keeps the first typed arm's type, as before.
- **`compareTo` on every receiver that has one.** `String.compareTo` /
  `compareToIgnoreCase` return Java's *difference* (the first differing `char`,
  else the length difference) rather than only its sign — programs print the
  number, so the sign alone would be wrong. The boxed types do not agree on
  which number: `Integer`/`Long`/`Double`/`Float` answer the sign,
  `Byte`/`Short`/`Character` the arithmetic difference, and `Boolean` is
  `false < true`. The receiver's static Java type therefore rides along to
  `JCOMPARE_TO` as a tag, and the runtime value classifies the ones the compiler
  could not name. Before that, every non-`String` `compareTo` compared two
  `toString`s as text — `Integer.valueOf(10).compareTo(9)` answered -8
  (`'1' - '9'`) where Java answers 1, and a user `Pt` whose own `compareTo`
  returns 5 answered -1.
- **Multi-dimensional arrays.** `new int[m][n]` (rectangular), `new int[m][]`
  (jagged, inner rows `null`), `a[i][j]` read/write, nested array literals
  (`{{1, 2}, {3, 4}}`), and `.length` at each level. Rows are reference arrays,
  so aliasing holds.

## Runs wrong rather than being rejected

No construct is *silently* mis-run: every case where javars computes something
other than Java is named in "Modeled with a documented simplification" below,
and each is a deliberate, bounded model rather than a bug found and left.

Some of those simplifications do print a different answer for a program `javac`
accepts, and it is worth naming which. The first is a missing *conversion*
javars's untyped runtime never performs, not wrong arithmetic; the next two are
storage-model differences:

- `int` arithmetic whose operand types are not statically known keeps fusevm's
  64-bit result rather than wrapping at 32 bits.
- **A regular expression's empty match never falls inside a surrogate pair.**
  The match engine walks code points, so an empty match after one before an
  astral character resumes after the whole pair, where Java's `Matcher` steps
  one `char` and matches again between the halves: `"h😀i".split("")` is
  `[h, ?, ?, i]` in Java (the halves printed as `?`) and `[h, 😀, i]` in javars,
  and `Pattern.compile("").matcher("h😀i")` finds at `0,1,2,3,4` in Java and
  `0,1,3,4` in javars. A non-empty match is unaffected.
- ~~A subclass that **re-declares a field its parent already declares** gets one
  cell rather than two.~~ — fixed (measured on `openjdk 21.0.13`): see "Field
  *hiding*" below. What remains is a receiver typed by a **bounded type
  variable**: `<Q extends B> String f(Q q) { return q.n; }` reads the topmost
  declaration's cell (`A.n`) where Java reads `B.n`, because a type variable
  erases to `Object` here rather than to its bound, so no static class selects
  the cell.
- **`keySet()`/`values()`/`entrySet()` are copies, not views.** Java's are backed
  by the map; javars builds a fresh set or list in the map's order. A *removal*
  through one is carried back to the map — `remove`, `removeIf`, `removeAll`,
  `retainAll` and `clear` on the view, and `remove()` on its iterator — so
  `m.keySet().remove(k)`, `m.entrySet().removeIf(e -> …)` and
  `m.values().remove(v)` (the first entry holding `v`, in iteration order) all
  shrink the map as in Java. What the copy still cannot do is follow the map.

  The navigable range and descending views — `headMap`/`tailMap`/`subMap`,
  `headSet`/`tailSet`/`subSet`, `descendingMap`/`descendingSet`,
  `navigableKeySet`/`descendingKeySet` — are copies on the same terms: in
  range, sorted by the source's comparator (or presented and navigated in
  reverse), with removals carried back to the source. An *insertion* through
  one (`put`, `add`, `merge`, …) is refused with a javars error rather than
  kept from the source, and a copy does not see a later change to the source.

  `List.subList` *is* a real aliasing view (above); these three are not. Two
  consequences, both measured on `openjdk 21.0.12.1`:

  ```java
  Map<String, Integer> m = new LinkedHashMap<>();
  m.put("a", 1); m.put("b", 2);
  Set<Map.Entry<String, Integer>> es = m.entrySet();
  m.put("c", 3);
  System.out.println(es.size());               // Java: 3     javars: 2
  System.out.println(m.entrySet() == m.entrySet());  // Java: true  javars: false
  ```

  A held view does not see later changes to the map, and the view object is
  rebuilt per call where Java's map caches one and hands back the same object.

  A held `entrySet()` queried after a later `put` used to abort with
  `RefCell already mutably borrowed` (`map_value_of`, the per-entry repair,
  reading the heap while the set call held it exclusively). It now answers
  from the snapshot like the other views: the entries a collection call
  compares — its arguments, and the elements of an `entrySet()` receiver —
  are brought level with their map before the call takes the heap, so
  `es.contains(Map.entry("a", 9))` after `m.put("a", 9)` is `true` as in Java.
  An entry held in some *other* collection is not levelled first, and is
  compared at the value it last showed: after `List<Map.Entry<String,
  Integer>> l = new ArrayList<>(m.entrySet()); m.put("a", 7);`,
  `l.contains(Map.entry("a", 7))` is `false` here and `true` in Java (measured
  on `openjdk 21.0.13`) until something reads the entry (`l.get(0).getValue()`
  repairs it).

  The *entries inside* an `entrySet()` are not copies in that sense: a map hands
  out one `Map.Entry` per key and keeps handing back that same object, its
  `getValue()` follows the map, and it detaches when its key is removed — see
  the `Pair::detached` doc comment in `src/host.rs` for the measured sequence.
  Only the surrounding set is a snapshot.

  Copying is also why a cast of a `keySet()`/`values()` result names the set or
  list javars modeled it as rather than `HashMap$KeySet`. An `entrySet()` result
  is exempt: it carries the map's own view class, so
  `m.entrySet().getClass().getName()` is `java.util.LinkedHashMap$LinkedEntrySet`
  as in Java.
- **An arithmetic fault raised inside a lambda escapes the enclosing
  `try`/`catch`.** This is one of the two VM-level limits on record — a pending
  exception is checked after a `CallBuiltin` but not after an arithmetic op — and
  it is reachable from every collection method that re-enters the VM to run a
  user body. Measured on `openjdk 21.0.12.1`:

  ```java
  List<Integer> l = new ArrayList<>(List.of(1, 2));
  try { l.forEach(x -> { int y = x % 0; }); }
  catch (RuntimeException e) { System.out.println("caught"); }
  // Java: caught     javars: java.lang.ArithmeticException: / by zero (uncaught)
  ```

  `forEach`, `sort`, `removeIf` and `replaceAll` all behave this way, and all of
  them catch an *explicitly thrown* exception (`throw new
  IllegalStateException(…)`) correctly — the gap is the implicit fault, not the
  re-entry. The fix belongs in fusevm, which javars does not modify.
- **A `char` a lambda returns stays a code point when nothing names the
  reference type it returns.** The conversion to a `Character` is driven by the
  single abstract method's declared return type, so it happens for every
  functional interface in the prelude and for the two stream stages whose
  result is a reference by signature — `mapToObj`, and `map` on a pipeline the
  compiler can read as a `Stream` (`"abc".chars().mapToObj(c -> (char) c)` is
  `[a, b, c]`, and `IntStream.map` still widens the same body to `97`). So do
  the `Collectors` factories (every lambda but their predicates, `ToXFunction`s
  and comparators), `Optional`'s `map`/`flatMap`/`or`/`orElseGet` on a
  receiver recognisably an `Optional`, `Map`'s `compute*`/`merge`/`replaceAll`,
  `List.replaceAll`, a reference stream's `reduce`, and `Stream.iterate`/
  `generate`. What remains is a lambda passed where the receiver's type is not
  recognisable — an `Optional` held in a `var` initialized by an unmodeled call,
  say — which keeps the code point.
- ~~**A `Class` value prints as its bare name once its static type is lost.**~~
  — fixed: a class is a `Class` object now (see "Class literals" below), so
  `Object o = String.class; System.out.println(o)`, `"" + o`,
  `String.valueOf(Integer.class)` and a `getClass()` result held in a `var`
  all print `class java.lang.String` (or `interface java.util.List`), as on
  `openjdk 21.0.13`.
- **A generic call's inferred bounds are checked where javars can decide
  them.** A return variable bound by an argument, a lambda or a method
  reference that conflicts with its target is refused as `javac` refuses it
  when the target is a primitive (`int x = id(1.5)`), a final JDK class
  (`String s = id(5)`) or a user class (`B y = id(new A())`), and against
  any other JDK type, its type arguments included: `List<String> l = id(5)`,
  `Comparable<String> c = id(5)`, `Comparable<Number> c = id(5)`,
  `Iterable<String> it = id(new Baz())` for a `Baz implements
  Iterable<Integer>`, and `Runnable r = id(new ArrayList<Integer>())` are
  refused (`openjdk 21.0.13`). A JDK class's supertypes, with their type
  arguments, come from `src/jdk_supertypes.rs`, which
  `scripts/GenJdkSupertypes.java` generates off the real JDK by reflection.
  A wildcard argument (`Comparable<? extends Number>`) is checked only for
  being unrelated, since javars keeps its upper bound. Every target keeps
  its type arguments to the check — a local declaration, an assignment to a
  local, field or static, a parameter (static, instance or constructor), and
  a `return` — and a bound typed by a generic JDK class has its arguments
  carried into that class's supertypes (`id(new ArrayList<Integer>())`
  against `List<String>` is refused). When the argument binding the
  variable is itself a generic call, `javac` reports the type argument it
  supplies against that call's own variable (`id(List.of(1))` against
  `List<String>` names `List.of`'s `E`); javars names it from
  `src/jdk_generic_statics.rs`, which `scripts/GenJdkGenericStatics.java`
  generates off the real JDK, or from a user generic method's declaration.
  A diamond argument is inferred jointly the same way, and is named by its
  own class's type parameter at the conflicting position, through the
  supertype the target names (`id(new HashMap<>(Map.of(1, "a")))` against
  `Map<String, Integer>` is `HashMap`'s `K`, against `Iterable<String>` an
  `ArrayDeque<>`'s `E`).
- ~~**Compile errors `javac` reports that javars accepts.**~~ — fixed, each
  refused in `javac`'s words (measured on `openjdk 21.0.13`): a member inner
  class created with no enclosing instance (`an enclosing instance that
  contains O.I is required`, or `non-static variable this cannot be
  referenced from a static context` from its own class's static code); two
  unrelated inherited `default`s (`types A and B are incompatible`); a call
  that can reach only another top-level class's `private` methods (`has
  private access`); a bodiless `private` interface method; an override or
  implementation that weakens access (`cannot implement`/`cannot override`);
  a static field initializer reading a later static field by simple name,
  an expression lambda in it included (`illegal forward reference`); a
  `static final` field assigned nowhere in the static initialization; and an
  element read through `? super` into anything but `Object` (`CAP#1 cannot
  be converted to Integer`). Definite assignment and forward references
  are now the flow pass's (see "Definite assignment" under "Implemented"):
  a `static final` assigned on one branch only is refused, and a forward
  reference is seen inside a block lambda and in an instance initializer as
  well. The `? super` read is recognised through any receiver whose
  declared type carries the wildcard — a local, parameter, `for` variable,
  field, or a user method's or record accessor's result — by the
  collection, map, iterator and `Optional` methods that answer the element
  (or a sorted map's key), into a local, an assignment or a `return`
  (`src/flow.rs`, `element_slot`). It used to be keyed on the method name
  alone and so refused the `boolean` overloads `javac` accepts
  (`l.remove((Object) x)`, `set.remove(x)`, `m.replace(k, old, new)`).
  The wildcard also survives the JDK methods whose result is typed by the
  receiver's element (`l.iterator().next()`, `l.stream().findFirst().get()`,
  a stream's `filter`/`sorted`/`min`, `subList`, a map's `keySet()` and
  `values()`), and a `var` bound to such a read is typed `Object` when read
  again (`Object cannot be converted to Integer`). Not seen: a `? super`
  nested inside another type argument (`m.get(k).get(0)` on a
  `Map<String, List<? super Integer>>`, which the type-argument
  normalization reads as `List<Object>`), and a wildcard on a user generic
  class's own type parameter.
- **An overload `javac` cannot infer is run.** `System.out.println(w.stream()
  .collect(Collectors.groupingBy(String::length, TreeMap::new,
  Collectors.counting())))` is refused by `javac` (openjdk 21.0.13: `method
  println in class PrintStream cannot be applied to given types`, the
  collector's `R` getting incompatible bounds against `println(String)`);
  javars, which resolves `println` by the argument's runtime value, prints
  `{1=2, 2=2, 3=2}`. The same collector assigned to a variable first compiles
  in both.
- ~~**`PatternSyntaxException`'s message is fancy-regex's.**~~ — fixed: the
  JDK's description, index, pattern and message, from the parser port in
  `src/regex_syntax.rs` (see the regular-expression entry). Measured on
  `openjdk 21.0.13`.

Everything else javars accepts runs with Java's meaning, and the differential
fuzzer (`parity-fuzz`) generates none of the above precisely because they are
known.

### A duplicate declaration is rejected, with one exception

A compilation unit that declares the same name twice is not a program `javac`
would run, but javars *did* run it — against whichever declaration the table it
landed in happened to keep. Every one of those tables is keyed by name, and
they do not agree on which duplicate wins: the class table
(`resolve_classes`' `out.insert`) and a class's field list keep the **last**,
while fusevm's `sub_entries` lookup returns the **first**. So

    class Pt { int v() { return 1; } }
    class Pt { int v() { return 2; } }   // javars printed 1
    class C  { int x = 1; int x = 2; }   // javars printed 2

each answered silently, and the two forms that *did* fail failed at the caller:
a duplicate `static` method as "no `f` overload matches 1 argument(s)" and a
duplicate constructor as "no constructor taking 1 argument(s) (declared arities:
`[1, 1]`)" — that repeated `1` being the duplicate itself, reported as though
the call were at fault.

`Compiler::check_duplicate_declarations` now rejects all of them at the
declaration, in `javac`'s own wording: a duplicate class, field, instance or
`static` method (keyed by name **and** parameter types, so real overloading is
untouched), constructor, `enum` constant, or parameter name.

The exception is a **duplicate local variable**, which still runs and keeps the
last assignment:

    int x = 1;
    int x = 2;   // javac: "variable x is already defined in method main(String[])"

Java's rule is scoped, not flat — two sibling blocks may each declare `x`, but a
nested block may not redeclare an enclosing local — and javars's `MethodScope`
is one flat set per method, with sibling blocks deliberately sharing a slot.
Detecting this needs block-scope tracking that does not exist yet; a flat check
would reject the sibling-block form that Java accepts, which is the worse error.

## Not implemented (parse or compile errors today)

- **The JVM-describing `System.getProperty` keys** are refused: they
  describe a JVM.
- **`Enum.valueOf` on a `Class` value** is refused (`cannot find symbol:
  Enum`). `Enum.valueOf(Color.class, name)` with the class literal written out
  is modeled, as `Color.valueOf(name)` is.
- ~~**A user class cannot extend a JDK collection.**~~ — fixed. `class Lru<K, V>
  extends LinkedHashMap<K, V> { protected boolean removeEldestEntry(…) { … } }`
  — the usual LRU cache — `class Stack2 extends ArrayList<Integer>`, a subclass
  of such a subclass, and an anonymous `new LinkedHashMap<>(16, 0.75f, true)
  { … }` run. The collection shapes are host objects rather than classes, so
  the superclass constructor (`super(…)`, explicit or implicit) builds the
  collection and the object's heap slot becomes it (`JCOLL_GRAFT`); the class
  and its fields ride in a side table keyed by the same handle. A member the
  user classes do not declare is the collection's (qualified, unqualified, or
  `super.m(…)`); `getClass`, `instanceof` and casts answer the user class; a
  `toString` override renders the object wherever it is printed; and an
  override is dispatched virtually even through a `List`/`Map` static type.
  `removeEldestEntry` is consulted after every insertion that adds a mapping
  to a `LinkedHashMap` subclass, as `afterNodeInsertion` does. The access-order
  flag of `new LinkedHashMap<>(cap, load, accessOrder)` may be any `boolean`,
  not only a literal. The "double brace" initializer (`new ArrayList<>() {{
  add(1); }}`) keeps its own lowering to the collection it fills, and its
  `getClass()` names the anonymous class (`T$1`) as Java's does. Measured on
  `openjdk 27.0.1.1`.
- **Whole library areas that are not modeled are refused by name**, never run
  with a guessed meaning: object serialization, `Calendar`, `ProcessBuilder`,
  `java.net`, and reflection beyond `Class`'s own description of a type. Each is
  ``javars: unknown class `X` `` or ``cannot find symbol: `X` `` at the first
  use, so a program that needs one fails at compile time rather than printing a
  wrong answer.
- **Threads are coroutines on one OS thread.** `Thread`, monitors and
  `java.util.concurrent` run concurrently but never in parallel
  (`src/host/threads.rs`): a thread gives way where it would block, and in a
  loop once its time slice is spent. That is a schedule Java allows, so a
  correctly synchronized program cannot tell; one with a data race sees fewer
  of its lost updates than a JVM shows, and nothing runs faster for having
  more threads.
- **A compact source file's class is named `Main`**, where `java` names it after
  the file, which shows only in the binary name of a type declared in it. A
  statically imported name is taken as hidden throughout the unit by any
  declaration of that name in it, not only within that declaration's scope; a
  use outside that scope is then a compile error.
- **A text writer over a user-written `OutputStream`** works when the stream
  extends or wraps one over a file, an array or the console, and otherwise
  raises `UnsupportedOperationException`: the host's writers cannot call back
  into the program.
- **No stack traces are kept.** `Throwable.getStackTrace`, `Thread.getStackTrace`
  and `printStackTrace(PrintWriter)` are refused by name; `printStackTrace()`
  writes the exceptions to standard error without their `at` lines.
- **`java.text` and `java.time` format in English, or the root locale.**
  `NumberFormat` and `DecimalFormat` also know the separators of the other
  `Locale` constants javars names; `String.format` refuses those locales.
- **A `System.getProperty` key that describes the JVM** (`java.version`,
  `java.home`, …) stops the program; those that describe the machine or the
  user (`user.dir`, `os.name`, `java.io.tmpdir`, …) are answered.
- **`java.math` is modeled except for a few corners.** `BigInteger`, `BigDecimal`,
  `MathContext` and `RoundingMode` follow the JDK's arithmetic, preferred
  scales, rendering, `%f`/`%e`/`%g` formatting (`Formatter.print(BigDecimal)`)
  and exception messages. Not covered: `BigDecimal.pow(n, mc)`,
  `toEngineeringString`, the legacy `BigDecimal.ROUND_*` constants,
  `BigInteger.probablePrime` and the `Random`-taking constructors, and
  non-ASCII digits in a numeric string. A `RoundingMode` is
  accepted and printed but cannot be a `switch` selector. `isProbablePrime` is a
  deterministic Miller-Rabin test over fixed bases rather than the JDK's
  randomized one, so the two agree except on contrived pseudoprimes.
- ~~**A `char` element is two things in a collection.**~~ — fixed. Every `char`
  entering a collection element or key — `add`, `push`, `put`, the `List.of`/
  `Set.of`/`Map.of`/`Arrays.asList` factories, the `Collections` statics, a
  stream's `mapToObj(c -> (char) c)` — is a real `Character` box, so
  `Map.of('A', 1).get("A".charAt(0))` finds its key, `stack.peek() == '('`
  unboxes, `(char) (list.get(0) + 1)` adds, and `getClass()` is `Character`.
  Measured on `openjdk 21.0.12.1`.
- ~~**A `char` cast to a reference type stayed a bare code point.**~~ — fixed.
  `(Object) c`, `(Comparable<Character>) c` and any other reference cast of a
  `char` now box it to `Character` (JLS 5.1.7), the way an assignment
  `Object o = c` already did; before, `println((Object) 'c')` printed `99`,
  its class was `Integer`, and `((Object) c).equals(99)` was `true`. Alongside
  it, `compareTo` on a boxed receiver whose static type the compiler could not
  name — a `Comparable<Character>` local, an erased `List.get`,
  `Comparator.naturalOrder()` — now reads the box's own class, so a
  `Character`, `Short` or `Byte` answers the difference (`'c'` vs `'a'` is 2)
  rather than the sign `Integer.compareTo` gives. Measured on `openjdk 25.0.2`.
- **`Stream.iterator()` and `IntStream.iterator()`** are refused
  (``unsupported Stream method `iterator` ``). A JDK stream iterator pulls
  elements lazily, one `next()` at a time, so a `peek` or a side-effecting
  `map` interleaves with the caller and an infinite source works; javars's
  pipeline is push-driven (`stream_drive` hands each element through every
  stage in one call) and has no way to suspend between elements. Materializing
  the stream at the call would reorder those side effects and hang on
  `Stream.iterate(…)` without a `limit`, so it is not done.
- ~~**A hash container keyed by an `Optional` of a user class misses.**~~ —
  fixed: the user `equals` plan (`eq_plan`) sees through an `Optional` to the
  value it holds, as `Optional.equals` is `Objects.equals` of the values, so
  `set.contains(Optional.of(new K(5)))`, `map.get(Optional.of(k))` and
  `list.contains(…)` find an equal `Optional` of a record or of a class with
  its own `equals`/`hashCode` (measured on `openjdk 21.0.13`).
- ~~**`EnumSet.complementOf` and `EnumSet.range`**~~ — implemented: the
  compiler reads the enum type off the arguments' static type and hands the
  host its `values()` array, so `range` is the constants between the two
  ordinals (`IllegalArgumentException: B > A` when reversed) and
  `complementOf` the ones the set lacks.

- ~~**A `\uXXXX` escape that names a lone surrogate is refused.**~~ — fixed.
  A surrogate escape is one UTF-16 unit, as JLS 3.3 makes it: `"\ud83d\ude00"`
  is the one astral character, `"\ud83d".length()` is 1, and `'\ud83d'` is
  55357. javac (openjdk 21.0.13) also accepts an astral character between a
  `char` literal's quotes — raw, or as its two escapes — and the literal is its
  high surrogate; javars matches. Measured on `openjdk 21.0.13`.
- **The code points `U+10F800..=U+10FFFF` cannot be held as characters.**
  javars stores an unpaired surrogate as one of them (`src/jstr.rs`), so a
  source file holding one, `Character.toChars`/`toString`/`appendCodePoint` of
  one, text read from `System.in` holding one, and `new String(bytes, …)`
  decoding one are refused with a javars error (Java reads the character).

- **`StackOverflowError` is raised only in a program that names it, and
  `OutOfMemoryError` never is.** A program that mentions `StackOverflowError`
  has the depth of the call stack checked on entry to each of its methods, and
  one past a fixed depth throws. The depth is a constant, not a stack size, so
  *how deep* a program gets is not the JDK's figure (nor is it the same between
  two JVM runs). In any other program unbounded recursion runs until the OS stops
  it. javars's call frames are heap-allocated `Vec` entries, not native stack
  frames, so there is no stack to overflow: `static int f(int n) { return f(n+1); }`
  returned nothing after 20s under `gtimeout` (rc=124) where a JVM throws in
  milliseconds, and a *bounded* recursion of depth 100000 that the JDK refuses
  (`Exception in thread "main" java.lang.StackOverflowError`) javars completes
  and prints `100000`. `new int[Integer.MAX_VALUE]` and
  `Arrays.copyOfRange(new int[]{1}, 0, Integer.MAX_VALUE)` likewise hang where
  the JDK answers `OutOfMemoryError: Requested array size exceeds VM limit`.
  Both are `Error`s, not `Exception`s, but both are catchable and both are
  therefore observable. The depth check is a `CallBuiltin` in the prologue of
  every method, which aborts JIT trace recording and taxes every call, so a
  program that never names the error does not pay for it. Doing it only for
  methods in a call-graph cycle would confine the cost, and is the shape an
  unconditional check should take; it is not built.
- **A loop that touches an array element does not reach native code.** Every
  `for`, `while` and enhanced `for` is emitted rotated, which is the shape
  fusevm's tracing JIT needs, and `--tiers` reports `reaches native code true`
  for all three over primitives. An *array* loop is refused a step earlier —
  `trace-eligible=false`, not `traced=false` — because javars models a Java
  array as a host handle whose element access lowers to `Op::CallBuiltin`,
  which the trace tier rejects outright (`is_trace_op_allowed_at`, fusevm
  0.23.0 `src/jit.rs:6670`).

  Lowering arrays onto fusevm's *own* array ops would not close it: neither
  tier compiles `ArrayGet`, `ArraySet`, `ArrayLen`, `MakeArray` or `ArrayPush`
  either, so the refusal would move one op earlier rather than lift. That is
  asserted rather than asserted-about — `src/tiers.rs` asks the JIT directly,
  op by op, and is the test that will say when a later fusevm compiles them.
  Closing this needs codegen inside fusevm, not a different lowering here.

  `for (;;)` is a separate and permanent boundary: it has no test to branch on,
  so its back edge cannot be the conditional branch a trace closes with.
- **A `HashMap` bin that treeifies is iterated in tree order by the JDK and in
  chain order here.** Eight or more keys with the same bucket index in a table of
  64 or more become a red-black tree whose root is moved to the front of the
  bin, so a set such as `i * 64` for `i < 13` iterates `[192, 0, 64, 128, …]`
  where javars lists `[0, 64, 128, 192, …]`. Keys that spread (every
  ordinary key set) are unaffected; the sizing schedule up to the treeify
  threshold is exact.
- **`Collections.unmodifiableCollection(c)` answers `equals` by content.** The
  JDK's wrapper does not override `equals`, so it is equal only to itself; the
  wrapper here is an immutable copy refreshed from its target on every read.
  The wrapper's class names (`getClass().getName()`) are the `List.of`/`Set.of`
  ones, and `contains(null)` on a wrapper of a list raises
  `NullPointerException` as `List.of(...).contains(null)` does, where the JDK's
  unmodifiable wrapper answers `false`.
- **A `LinkedList`, `ArrayDeque` or `PriorityQueue` iterator is `ArrayList`'s.**
  The three share the list shape, so an enhanced `for` that shrinks one of them
  past its cursor follows `ArrayList` (`cursor != size`, then a
  `ConcurrentModificationException`): `LinkedList` ends the loop silently there
  and `ArrayDeque` keeps walking its own array.
- **`Integer.parseInt` reads ASCII digits only.** The JDK reads any Unicode
  decimal digit (`Integer.parseInt("١٢")` is 12, as `Character.digit` does).
- ~~**`ArrayStoreException` is raised by an element store only.**~~ — fixed.
  `System.arraycopy` into a reference array stores each element as an
  assignment would and stops at the first one the destination's element type
  refuses — the earlier elements stay written — with the JDK's
  `arraycopy: element type mismatch: can not cast one of the elements of
  java.lang.Object[] to the type of the destination array, java.lang.String`;
  `Arrays.fill` (both forms) fails its first store, naming the value's class.
  Measured on `openjdk 21.0.13`.
- **`Throwable.getStackTrace()` and the frames of `printStackTrace()`.** javars
  keeps no call-site table (see the uncaught-report entry above), so a stack
  trace has no frames to print: `printStackTrace()` writes the throwable's
  `toString()`, a `\tSuppressed: ` line per suppressed exception and a
  `Caused by: ` line per cause to standard error, without the `\tat …` lines
  between them. Suppression *is* implemented: `addSuppressed` (with the JDK's
  `Self-suppression not permitted` and `Cannot suppress a null exception.`
  refusals) and `getSuppressed()`, which try-with-resources fills. Cause chaining *is* implemented: `getCause()`, `initCause`
  (with the JDK's `Can't overwrite cause with …` and `Self-causation not
  permitted` refusals), and the `(String, Throwable)` and `(Throwable)`
  constructors on exactly the modeled throwables that declare them in the JDK —
  `Throwable`, `Error`, `Exception`, `RuntimeException`,
  `IllegalArgumentException`, `IllegalStateException`,
  `UnsupportedOperationException`, `ConcurrentModificationException`,
  `NoSuchElementException` — so `new ArithmeticException("x", e)` stays a compile
  error. `(Throwable)` takes the cause's `toString()` as its message.
  `getLocalizedMessage()` is supplied, being `getMessage()` verbatim.
- **An unmodeled `catch` type is a compile error.** javars models the throwable
  subset in `src/prelude.rs`; a `catch` naming anything else — a name that does
  not exist (`catch (TotallyBogusException e)`), or a real JDK throwable outside
  the subset (`catch (StackOverflowError e)`, `catch (java.io.IOException e)`) —
  is ``javars: unknown class `X` (line N)``. `javac` rejects the first and
  accepts the other two, so this is stricter than Java for a name the JDK
  defines. It is deliberate, and it replaces something worse: the arm used to
  *compile*, `JINSTANCEOF` answered `false` for every throwable, and the handler
  was dead code — so the one place a program states what it handles silently
  handled nothing. `new` and `throw` already enforced the same rule; only `catch`
  did not. Each alternative of a multi-catch is checked separately, so a good
  first alternative does not launder a bad second one.
- ~~**Streams**~~ — implemented: the sources, the intermediate stages with
  Java's laziness, the terminals, the `Collectors` factories, and
  `Optional`/`OptionalInt`/`OptionalLong`/`OptionalDouble` (see README). The
  note below is kept for the reasoning about how a host object drives user
  lambdas.

  This entry used to say the obstacle was *where a lambda can be called from* —
  that "a host builtin cannot re-enter the VM", so a stream could not be a host
  object calling `map`'s function per element, and the pipeline would have to be
  fused at compile time. **That was wrong**, and it is worth being precise about
  why, because the same sentence appears elsewhere in this file for a case where
  it *is* true.

  fusevm has two host-callback shapes and only one of them is VM-less:

  | callback | type | gets a `VM`? |
  | --- | --- | --- |
  | registered builtin | `BuiltinHandler = fn(&mut VM, u8) -> Value` | **yes** |
  | numeric hook | `NumericHook = Arc<dyn Fn(NumOp, &Value, &Value) -> …>` | no |
  | sited numeric hook | `SitedNumericHook`, whose `NumericCall` carries `op`/`a`/`b`/`chunk`/`ip` | no |

  A builtin holds `&mut VM`, and javars already re-enters through it:
  `host::run_sub` pushes a frame and calls `vm.run()`, `host::invoke_closure`
  wraps that, and `coll_method`'s `forEach` and `sort` arms call a user lambda
  once per element — including a lambda that calls a user `static` method,
  assigns a `static` field, allocates its own collection, and re-enters a
  collection builtin from inside, all matching `java`. So a stream *can* be a
  host object: `stream()` allocates one, each intermediate pushes an op onto it,
  and the terminal drives the elements through the chain with `invoke_closure`,
  exactly as `forEach` already does. Compile-time fusion is one way to build
  this, not the only way.

  The `default` and `static` members the JDK's functional interfaces carry are
  all implemented, `Comparator.comparing`/`naturalOrder`/`reverseOrder`
  included. They order *arbitrary* elements by their natural ordering, which was
  out of reach while the only `compareTo` a prelude body could call on an element
  it cannot type was the `String` one; with the erased receiver now dispatching
  on the runtime class they are the JDK's own bodies, transliterated
  (`(a, b) -> a.compareTo(b)` and so on). The same lambda is what the compiler
  supplies for a sort that names no comparator — `Collections.sort(l)`,
  `l.sort(null)`, and `Arrays.sort` on a reference array with no comparator or a
  `null` one — because the host's natural order knows numbers and strings
  and answered "equal" for everything else, so a `List` of a user `Comparable`
  came back in insertion order.
- ~~**Class literals** (`C.class`, `int.class`)~~ — implemented. A class is a
  `java.lang.Class` object holding its binary name, one per name, so a literal
  and `x.getClass()` on an instance of it are the same object (`==` holds), its
  `equals`/`hashCode` are identity, it is distinct from the `String` of its name
  (`String.class.equals("java.lang.String")` is `false`), and it renders as
  `Class.toString()` does (`class T$A`, `interface T$I`, `int`). It answers
  `getName`, `getTypeName`, `getSimpleName`, `isInterface`, `isArray`,
  `isRecord`, `isEnum` and `isAnonymousClass`. A declared class
  answers from the nesting-aware name the compiler already keeps, so `A.class`
  inside `T` is `T$A`; a JDK name is qualified through the same `jdk_name` the
  runtime path uses, so a literal and `getClass().getName()` on one type cannot
  disagree; and a primitive is its own keyword (`int.class.getName()` is `int`).
  `synchronized (C.class)` follows from it. What is still missing is everything
  a real `Class` object does BEYOND its name — no `isInstance`, `getSuperclass`,
  `getDeclaredMethods` or reflection of any kind (`` unsupported Class method
  `isInstance` with 1 argument(s) ``).
- **Most of the standard library.** The `Math`/`Integer`/`Long`/`Double`/
  `Boolean`/`Character`/`String`/`Arrays`/`Collections` statics listed above,
  the `Objects` members, the `String` instance methods, and the `java.util`
  collections are the whole
  library surface, with console and text input (`Scanner`, `BufferedReader`
  over `InputStreamReader`/`StringReader`, `StringTokenizer`), console output
  through the `java.io` writers and print streams (`PrintWriter`,
  `BufferedWriter`, `OutputStreamWriter`, `StringWriter`, `PrintStream`,
  `BufferedOutputStream`; a `StringWriter`'s text lives in the `StringBuffer`
  `getBuffer()` returns), `java.util.Random`
  (a port of the JDK's generator, so a seeded sequence is the JDK's),
  `java.util.BitSet`, `java.util.regex.Pattern`/`Matcher`, the
  `Int`/`Long`/`DoubleSummaryStatistics` classes, and `AtomicInteger`/`AtomicLong`/
  `AtomicBoolean` (whose operations are the plain read-modify-writes they
  name, no thread being switched inside one), and the packages of
  `src/jdklib` — text files, threads, `java.time` and the rest. A stream is evaluated
  in one thread whatever `parallel()` would ask for, which is observable only
  through a side-effecting pipeline's *ordering* — Java makes no ordering
  promise for one either. An iterator over a `Set` is not fail-fast, because a `Set` carries no
  modification counter for it to check; Java's raises
  `ConcurrentModificationException` there too. `Math.powExact` and the
  `unsignedMultiplyExact`/`unsignedPowExact` pair are on the same footing: a
  call is a compile error naming the method. `System` carries its three
  streams and `exit`, `arraycopy`, `currentTimeMillis`, `nanoTime`,
  `lineSeparator`, `getProperty`, `getenv`, `identityHashCode`, `setOut` and
  `setErr`; any other member call (`setIn`) stops the program with
  ``javars: unsupported static method `System.setIn` with 1 argument(s)``
  when it is reached, and any other field is refused at parse time. A `Scanner` reads in the root locale only, as every
  other javars formatter does, and takes no custom delimiter
  (`useDelimiter`), radix, `findInLine`, or pattern argument.
- ~~**`Math.sin` and `Math.cos`**~~ — implemented. Every other transcendental — `tan`, `asin`,
  `acos`, `atan`, `atan2`, `exp`, `log`, `log10`, `log1p`, `expm1`, `cbrt`,
  `hypot`, `sinh`/`cosh`/`tanh`, `asinh`/`acosh`/`atanh`, `IEEEremainder`,
  `pow`, and `scalb` — is answered by `src/fdlibm.rs`, a line-for-line port of
  the JDK's own `java.lang.FdLibm` (openjdk 27) with every constant written as
  its exact bit pattern, and is bit-identical to `StrictMath`: a 30,000-argument
  sweep through huge `tan` reductions, `pow` over negative bases and subnormal
  results, and `IEEEremainder`/`hypot`/`atan2` over the whole exponent range
  hashes identically to openjdk 27. `Math` reaches `StrictMath` for these
  either by delegation or, where HotSpot has an intrinsic, through an intrinsic
  that agrees with it on aarch64 (200,000 random arguments each, measured on
  openjdk 27; an x86_64 JVM's Intel-derived intrinsics may round the last place
  differently). `sin` and `cos` are the two where it does not: their aarch64
  intrinsic disagrees with fdlibm on 7,725 and 6,507 of 200,000 arguments. They
  are answered by `src/hotspot_trig.rs`, a port of the stub
  `MacroAssembler::generate_dsin_dcos` emits
  (`macroAssembler_aarch64_trig.cpp`, openjdk 27): fdlibm's algorithm with its
  multiply-adds fused, the large reduction's first products summed in the
  opposite order, and `kernel_cos` reading the unreduced argument's high word
  (so its `qx` is always 0.28125 after a reduction). It matches `Math.sin`/`cos`
  of openjdk 25 and 27 on aarch64 bit for bit over 800,598 arguments
  spanning its three reduction branches, on which fdlibm differs for 85,880,
  the stub's NaN (`0x7ff0000000000001`, visible through
  `doubleToRawLongBits`) included. An
  x86_64 JVM answers them from its Intel-derived stub instead and may print a
  different last digit; javars prints the aarch64 one on every host.
  `Math::sin`/`Math::cos` are method references like the other transcendentals.
  `StrictMath.sin`/`cos` stay fdlibm: `StrictMath` *is* fdlibm, so that port
  answers them exactly, and every other `StrictMath` member is read as its
  `Math` namesake.
  `sqrt`, `abs`, `floor`, `ceil`, `round`, `max`, `min`, `signum`,
  `floorDiv`, `floorMod`, `toRadians`, and `toDegrees` are exact and supported,
  as are the `Math.PI`/`Math.E` constants — and so are `rint`, `copySign`,
  `ulp`, `nextUp`/`nextDown`/`nextAfter` and `fma`, which sit on the exact side
  of the same line: each is an IEEE operation or a walk over the bit pattern, so
  there is one right answer rather than a 1-ulp allowance. A 30x30 sweep of
  every pair drawn from the boundary values (both zeros, both infinities, NaN,
  `MIN_VALUE`, `MAX_VALUE`, the ties `rint` rounds to even, the subnormals) is
  byte-identical to openjdk 26.0.2.
- ~~**The bit-twiddling and wrapper statics**~~ — implemented. `Integer`/`Long`'s
  `bitCount`, `highestOneBit`/`lowestOneBit`, `numberOfLeadingZeros`/
  `numberOfTrailingZeros`, `reverse`/`reverseBytes`, `rotateLeft`/`rotateRight`,
  and the unsigned family (`divideUnsigned`, `remainderUnsigned`,
  `compareUnsigned`, `toUnsignedLong`, `toUnsignedString`, `parseUnsignedInt`);
  `Integer.decode` and `valueOf(String, radix)`; `Double`/`Float`'s
  `isFinite`/`max`/`min`/`sum`; `Boolean.logicalAnd`/`Or`/`Xor`; `Boolean.valueOf` and
  the `Boolean.TRUE`/`FALSE` constants; the `SIZE`/`BYTES` width constants of
  every wrapper, `Double`/`Float`'s `MAX_EXPONENT`/`MIN_EXPONENT`/`PRECISION`,
  `Character`'s `MIN_RADIX`/`MAX_RADIX`/`MIN_CODE_POINT`/`MAX_CODE_POINT`/
  `MIN_SUPPLEMENTARY_CODE_POINT`, and `Math.TAU`; `Short`/`Character`
  `reverseBytes`, `Character.toTitleCase`, and `Math.multiplyHigh`/
  `unsignedMultiplyHigh`; the `(int)` overloads of `Character.toUpperCase`/
  `toLowerCase`/`toTitleCase` answer an `int`, as Java's do; `Short`/`Byte`'s
  `parseShort`/`parseByte`/`valueOf`/`compare`/`toUnsignedInt`/`toString`/
  `hashCode`, with the JDK's `Value out of range` message. `Character`'s
  predicates follow Unicode's general categories rather than ASCII or Rust's
  properties — `isDigit`/`digit` take every script's decimal digits,
  `isLetter`/`isLetterOrDigit` exclude the `Other_Alphabetic` marks and letter
  numbers that `isAlphabetic` includes — and `isSpaceChar`, `isISOControl`,
  `forDigit`, `compare` and `charCount` are there too. A sweep of all 65,536
  `char` values through six predicates and `digit(c, 36)` is byte-identical to
  openjdk 27. `Character.toChars` and the `isJavaIdentifierStart`/`Part` pair are
  implemented too, read as code points (a lone surrogate is not U+0000) from
  tables enumerated from openjdk 27.
- **The regular-expression constructs with no faithful translation.** Regular
  expressions themselves are implemented (see the entry under "Implemented");
  what is refused — as a `PatternSyntaxException` naming the construct — is the
  tail that `fancy-regex` cannot reproduce: `\G`, `\X`,
  conditionals `(?(1)…)`, Unicode *blocks* (`\p{InGreek}`) and the
  `\p{javaLowerCase}` predicates, and the `(?m)`/`(?x)`/`(?d)`/`(?u)`/`(?U)`
  flags. OpenJDK *accepts* every one of these, so this is a deliberate
  difference: the engine would compile most of them into a subtly different
  language (`(?m)$` matches before a `\n` where Java's matches before any of its
  five line terminators; `(?x)` ignores whitespace inside a character class in
  Java but not in the engine), and a named error beats a silently different
  answer. `java.util.regex.Pattern`/`Matcher` are implemented over the same
  translation (see README); their `MULTILINE`, `COMMENTS`, `UNICODE_CASE`,
  `UNIX_LINES`, `CANON_EQ` and `UNICODE_CHARACTER_CLASS` flags are refused by
  name for the reason `(?m)`/`(?x)` are, and a `MatchResult` is a frozen
  `Matcher`, so its `getClass()` names `java.util.regex.Matcher`. Possessive
  quantifiers (`a*+`), atomic groups (`(?>…)`), `\cX` control escapes and
  `\0n` octal escapes were once on this list and are now translated: the engine
  spells the first two as Java does with the same never-give-back semantics,
  and the escapes decode to the character they name.
- ~~**`List.listIterator`**~~ — implemented, on `ArrayList.ListItr`'s cursor
  model: `previous`/`hasPrevious`, `nextIndex`/`previousIndex`, and `set`/`add`
  at the cursor, with `IllegalStateException` after an `add` and a
  `ConcurrentModificationException` when the list moved underneath.
- ~~**Two local types with the same simple name in one program**~~ —
  implemented: each local `record`/`enum`/`interface`/`class` is declared under
  `javac`'s binary name (`T$1P`, `T$2P`) and renamed within its declaring
  scope, so a second local `P` in another method is its own type;
  `getSimpleName()` drops the local ordinal (`P`).
- ~~**A local class that reads an enclosing local**~~ — implemented with
  `javac`'s lowering: each captured local becomes a field plus a trailing
  constructor parameter, threaded through `new`, `this(…)`, and `super(…)`. A
  local class declared in an instance method is inner, so the outer instance's
  fields and methods resolve through its enclosing instance.
- ~~**`Map.of`**~~ — implemented, as the immutable map Java returns: a
  `put` is `UnsupportedOperationException` and `Map.of(…) instanceof HashMap` is
  `false`.
- **`return <value>` from `main`.** `main` is `void`; only a bare `return;`
  (which ends the program) is accepted there. Value returns work in methods.
- ~~**`switch` *patterns***~~ — implemented: type patterns, record
  deconstruction patterns (nested, with `var`), `case null`, and guarded `when`
  labels, in switch statements and expressions, and record patterns in
  `instanceof`.
- **`EnumMap` and `EnumSet`.** `new EnumMap<>(K.class)`
  (and the copy constructor), `EnumSet.of`/`noneOf`/`allOf`/`copyOf` run: an
  `EnumMap` or `EnumSet` iterates in ordinal order, which is an enum's natural
  order — `Enum.compareTo` is supplied, the ordinal difference — so each is
  modeled as the `TreeMap`/`TreeSet` it behaves as, and prints, orders, and
  answers every query the same. One thing shows the model: `getClass()` names
  `java.util.TreeMap`/`TreeSet`. `range` and `complementOf` read the enum type
  off their arguments' static type (see the entry above).
- ~~**Sealed types.**~~ — implemented: `sealed`, `permits` and `non-sealed`
  are accepted, and a pattern switch over a sealed hierarchy needs no `default`.
- **A type *parameter* that shadows a class name.** `class Box<T>` inside a
  program that also declares a class `T` reads the declared return type `T` as
  that class, so `box.get().length()` is rejected as ``class `T` has no method
  `length` `` where Java erases the parameter to `Object` and dispatches at
  runtime. Generic code whose type parameters do not collide with a declared
  class name (the ordinary case) is unaffected.

## Modeled with a documented simplification

- **Types are not checked.** Declared types (`int`, `String`, …) are retained for
  diagnostics and for overload resolution / `/`-truncation typing, but do not gate
  execution — the runtime is dynamically typed on the fusevm value model.
  Type errors that `javac` would reject may run; definite-assignment errors
  do not (see "Definite assignment" under "Implemented").
  *Resolution* is checked, though: a name nothing declares is
  `javars: cannot find symbol: \`n\``, not a `null`. It used to read the unset
  cell, so `undefinedVar` printed `null` and `undefinedVar + 1` printed `null1`.
  So is a statically-`String` operand where `javac` wants a number: `"b" - 1`,
  `-s`, `(int) s`, `int x = s` and `s -= 1` are `javac`'s own errors
  (`bad operand types for binary operator '-'`, `incompatible types: String
  cannot be converted to int`).
- ~~**Class initialization is eager, not lazy.**~~ — implemented (JLS 12.4.1).
  A class whose static initializer is observable — a field initializer that is
  not a literal, a `static { … }` block, an enum's constants, or a superclass or
  `default`-method superinterface that has one — runs it once, on the class's
  first `new`, static call or non-constant static field access, after its
  superclass (and then the superinterfaces that declare a `default` method) has
  been initialized. A *constant variable* (`static final` with a literal
  initializer) is read without initializing anything — precisely, a primitive
  or `String` field whose initializer is a constant expression of literals,
  operators and primitive casts (`2 * 1.5`, `"a" + "b"`, `(int) 3.7`), while a
  `static final Integer` (any reference type but `String`) is an ordinary field
  whose read does initialize. A constant expression that reads another
  constant by name is not recognized as one. The entry class initializes
  before `main`; a class whose initializers only store literals is seeded up
  front, since nothing can observe when. Not modeled: a static *method
  reference* (`C::m`) and a `Class.forName` do not trigger initialization.
  An initializer that completes abruptly follows JLS 12.4.2: the exception
  reaches the use wrapped in an `ExceptionInInitializerError` (an `Error`
  escapes as itself), the class is erroneous from then on, and every later
  use throws `NoClassDefFoundError: Could not initialize class T$C`, caused
  by the `ExceptionInInitializerError` the JDK records (`Exception … [in
  thread "main"]`). Uncaught, it is reported as the
  `ExceptionInInitializerError` with a `Caused by:` line — the entry class's
  own initializer included.
- **Field *hiding*: one cell per declaration, chosen by the static type.** An
  instance is one map of fields. A name only one class in the chain declares
  is keyed by the bare name; a subclass that re-declares a field an ancestor
  declares keys its own cell apart (`ast::hidden_field_key`), so both coexist
  in the one instance, and every access picks the cell of the declaration the
  receiver's *static* class sees (JLS 15.11.1): a qualified read or write,
  `super.f`, a cast `((A) b).f`, an implicit-`this` name in either class's
  methods, compound and `++` updates, an inner class's `this$0` chain, an
  enum constant body, an anonymous class. So

  ```java
  class A { int n = 1; String w() { return "A" + n; } }
  class B extends A { int n = 2; String w() { return "B" + n + "/" + super.n + "/" + super.w(); } }
  B b = new B(); A a = b;
  System.out.println(b.w() + " " + a.n + " " + b.n);
  ```

  prints `B2/1/A1 1 2`, as on `openjdk 21.0.13`. A program without hiding
  emits exactly the bytecode it did before — every key is still the bare
  name — so it costs nothing there: a 600k-iteration field-update loop
  retired 91.2G instructions before and 91.1–91.3G after; a hiding loop
  costs about 0.7% more, for the longer key. A receiver whose class is not
  statically known reads the bare-named (topmost) cell; the one such shape
  a valid program writes is a bounded type variable (see "Runs wrong").
- **An unqualified name that is another class's `static` field is rejected, as
  `javac` rejects it.** javars resolves an unqualified static only against the
  enclosing class and its ancestors, so reading `v` from outside the class
  declaring `static int v` reaches no declaration — and the undeclared-name
  check makes that ``javars: cannot find symbol: `v` `` rather than a `null`
  read. Measured against `openjdk 21.0.12`: `javac` answers
  `error: cannot find symbol / symbol: variable v` and both exit non-zero.
  `C.v` is the spelling that works, and it is the only one valid Java uses.
  (This entry said the opposite until the undeclared-name check landed; it is
  kept, corrected, because "unbound" was the documented behaviour long enough
  to be worth contradicting explicitly. An *uninitialized local* is still
  unbound — see below — so the two are no longer the same case.)
- **`==` on objects and on strings is reference identity.** Object and array
  handles (`Value::Obj`) are identity-comparable, so `x == y`, `x == z` after
  `z = x`, and `obj.field == null` all behave like Java's reference `==`.

  A `String`'s identity is the `Arc` that [`fusevm::Value::Str`] already
  carries. Nothing wraps it and nothing is allocated for it — the identity was
  in the representation from the start, unread. `Op::LoadConst` hands back a
  clone of the pooled value, and the compiler pools one entry per distinct
  literal text (`Compiler::string_literal`), so Java's *interning* of string
  literals falls out of the pooling: `"ab" == "ab"` is `true`. Everything built
  at run time — a concatenation, a `substring`, a `String.valueOf`,
  `new String(…)` — allocates its own and is `==` to nothing else.

  The JDK's "returns this string if unchanged" contract is honoured, because
  `==` can now see it: `"ab".trim()`, `.strip()`, `.substring(0)`,
  `.toLowerCase()`, `.replace('x','y')`, `.concat("")`, `.repeat(1)` and
  `.toString()` all answer the receiver itself, and `String.valueOf(aString)`
  does too. `intern()` answers the pool's object, seeded from the chunk's
  literals before the run. A `switch` on a `String` selects by *text*, because
  Java's `switch` uses `equals` rather than `==`.

  A concatenation of compile-time constants is folded to one interned literal,
  as `javac` folds it — including a `static final String` *constant variable*
  (JLS 4.12.4), so `("a" + "b") == "ab"` and `(CONST + "") == "ab"` are both
  `true`. What is **not** folded is a `final` *local* initialized with a
  literal, which Java also treats as a constant variable: javars concatenates it
  at run time, so `f + "b" == "ab"` is `false` where Java answers `true`.
- **A boxed primitive is a real reference, in a *statically typed* position
  only.** `Integer`, `Long`, `Short`, `Byte`, `Character`, `Float` and `Double`
  each allocate a heap object with the `java.lang` class they name, cached over
  the range JLS 5.1.7 mandates (`-128..=127`, `0..=127` for `Character`, nothing
  for the two floating classes). So `Integer a = 127, b = 127; a == b` is `true`
  and the same pair at 128 is `false`; `Integer a = 1000; Integer b = a; a == b`
  is `true`, the two names denoting one box; `Integer.valueOf(1).equals(
  Long.valueOf(1))` is `false`; and `((Object) aLong).getClass().getName()` is
  `java.lang.Long`.

  The box is emitted where Java performs a *boxing conversion* and javars can
  see the types: assigning a primitive expression into a slot declared with a
  wrapper type (a local, a field, an array element, a parameter, a `return`, a
  conditional branch), an explicit `X.valueOf(x)`, and a cast `(Integer) x`. It
  is removed again at the matching unboxing conversion. An expression javars
  cannot type statically converts neither way — which is deliberate, because
  boxing a value that is already a reference would break the aliasing above.

  **`Boolean` is deliberately not boxed.** Its cache covers `true` and `false`
  both, so every autoboxed pair Java can produce is already the same object and
  `==` on them is always `true` — the box would buy no fidelity while putting a
  heap handle where the VM tests truth, which is not a numeric surface and so
  would not unbox.

  A primitive crossing into **any** reference position boxes, not just a
  wrapper-typed one: `Object o = 1000L` and `(Object) 1000L` produce a `Long`,
  a generic slot (`Box<Long>`'s `E`) produces one, and an `Object[]` element
  produces one — so `((Object) aLong).getClass().getName()` is
  `java.lang.Long` rather than the `java.lang.Integer` a bare `Value::Int`
  reads as. The argument of `x.equals(y)` and both arguments of
  `Objects.equals` box for the same reason: `equals` compares references, so
  `Integer.valueOf(1000).equals(1000L)` is `false`, which needs the argument to
  carry the `Long` class it autoboxes into.

  A primitive entering a **collection** element or key position is boxed too,
  which is what keeps a `Map` keyed on `1`, `1.0` and `1L` at the three entries
  Java's holds rather than the one a single numeric kind collapses them to, and
  makes `List<Integer> l; l.add(128); l.add(128); l.get(0) == l.get(1)` the
  `false` Java answers. An *index* argument is not an element and stays the
  `int` it is; the list methods that take one are a closed set
  (`Compiler::list_index_arg`). A `char` element boxes to a `Character` the
  same way.

  The collection *factories* — `List.of`, `Set.of`, `Map.of`, `Arrays.asList` —
  box their arguments for the same reason, so `List.of(128, 128).get(0) ==
  get(1)` is `false` and `Map.of(1, …, 1.0, …, 1L, …)` holds three entries.
  `Arrays.fill` deliberately does not: its value argument is an *array
  element*, so it takes the array's element type instead — an `int[]` slot
  holds the primitive, a `double[]` one the widened `2.0`, an `Integer[]` one
  the box.

  What is left is every position javars cannot type at all: an expression whose
  static type erasure has thrown away converts neither way, so a value that
  reached a collection from one — an element copied out of another erased
  container, a value returned by a method javars cannot type — is stored as the
  bare primitive and compares by value. Mixing the two is safe rather than
  merely tolerable: `value_eq` compares a box against a bare value by unboxing,
  so a lookup finds a key however it got there; it is only *two* boxes that
  compare by class. The collection key index is derived so anything `value_eq`
  calls equal lands in one bucket, and the cases where the correspondence is not
  provable (a `Float` key, a magnitude past 2^53 where several `long`s round to
  one `double`) fall back to the linear scan the index replaced.
- **What `instanceof` still cannot decide is what the value model does not
  record.** The type test is exact for every shape javars names (see the
  `instanceof` entry under "Implemented"); three answers are left, and each is a
  *representation* the model shares rather than a missing branch:
  * **A lambda answers `Object` and nothing else.** The closure carries its body
    and its captures, not the functional interface it was assigned to, so
    `((Object) aCalc) instanceof Calc` is `false` where Java says `true`.
    Recording the interface means threading the assignment's target type into
    closure creation, which is a change to how lambdas are lowered rather than
    to the type test.
  * **`Long`/`Short`/`Byte`/`Float`/`Character` cannot be separated from the
    wrapper that shares their representation.** `int` and `long` are one
    `Value::Int` and `double` and `float` one `Value::Float`, so `instanceof`
    answers the common member. Java's left operand has to be a *reference*
    (`42L instanceof Long` is `error: unexpected type … required: reference`,
    not an answer), so the observable is a boxed one: after `Object o = 42L;`,
    `o instanceof Long` is `true` on `openjdk 21.0.12` and `false` here, while
    `o instanceof Integer` after `Object o = 42;` agrees at `true`. This is the
    same erasure the reference cast documents just below, decided the other way
    — a cast cannot prove itself wrong and allows the sibling, while a type test
    has to answer a boolean and answers for the member programs actually write.
  * **`new LinkedList<>()` and `new ArrayDeque<>()` share the mutable-list
    shape an `ArrayList` has**, with the runtime class recorded beside it, so
    `getClass()`, `instanceof` and the reference cast answer `LinkedList` and
    `ArrayDeque` as Java does. An `ArrayDeque`'s `Deque`/`Queue` methods
    produce the reference's element order and empty-receiver behaviour, and it
    refuses a `null` element from every method of its add family. What the
    shared shape does not carry is the iterator: see the iterator entry above.

  The *reference cast* reads the same answer. It used to keep its own, narrower
  copy of "what class is this value" — one that named a `String`, a boxed
  primitive and a user instance and gave up on every collection — and a second,
  narrower copy of "which targets can be checked", an eleven-name `java.lang`
  list in the compiler that never emitted a check for a collection target at
  all. So `aList instanceof String` was `false` while `(String) aList` passed.
  Both copies are gone: the check reads `value_class` and
  `is_checkable_cast_target`, and a cast throws exactly when `instanceof` is
  false, `Object` and `null` aside. The `ClassCastException` message names the
  JDK's own implementation classes, including the ones that depend on the value
  rather than its kind — `ImmutableCollections$List12` at one or two elements
  and `$ListN` otherwise, `Arrays$ArrayList`, and a `subList` named for the root
  list it is a window onto.

  Two message shapes it does not reach. An **array** is declined outright rather
  than named: its element type is erased, so neither `[I` nor
  `[Ljava.lang.String;` is available, and `(String) anIntArray` passes where Java
  throws. A **`keySet()`/`values()` result** is a plain set or list here rather
  than a distinct view class, so the cast *throws* where Java throws but names
  what javars modeled it as — `java.util.LinkedHashSet` where Java says
  `java.util.HashMap$KeySet`, `java.util.Arrays$ArrayList` where Java says
  `java.util.HashMap$Values`. The control flow is right and only the class in the
  message is wrong; naming it exactly needs the view to be a shape of its own,
  which is the same change that would make it alias.
- ~~**A `Character` in a collection is a one-character String.**~~ — fixed: a
  `char` entering a collection boxes to a real `Character` (see the boxing
  entry above), so a list of them prints `[p, q]` through the box's rendering,
  and `==` between two elements is reference identity under the JLS 5.1.7
  cache — `true` for the same character up to `\u007F`, `false` above, as
  in Java.
- **`java Foo.java` is `javac Foo.java && java Foo`, not the JDK's source-file
  mode.** The two entry points select a different class to run. JDK 21's
  source-file launcher runs the FIRST top-level class in the file; `java -cp . T`
  runs the one named on the command line. javars runs the class that declares
  `main`, wherever it sits — which matches the second, so a file whose first
  declaration is not the main class runs here and is refused by the reference:

  ```
  $ cat T4.java
  enum Color { RED, GREEN }
  public class T4 { public static void main(String[] a) { System.out.println("T4 ran " + Color.RED); } }

  $ java T4.java                        # openjdk 21.0.12
  error: can't find main(String[]) method in class: Color
  $ javac T4.java && java -cp . T4
  T4 ran RED
  $ java T4.java                        # javars
  T4 ran RED
  ```

  The divergence is in the permissive direction — javars accepts a file the
  reference refuses, never the reverse — and no observable answer differs for a
  file the reference accepts. It matters mostly to the harness: `tests/parity.rs`
  replays the frozen corpus through `java T.java`, while
  `scripts/capture-parity.sh` captured it through `javac` + `java -cp . T`, so
  the script now requires a new record to produce the same output under BOTH
  before it is written. Four records predating that check declare an `enum`
  first, so the reference's source launcher prints nothing for them and only
  javars's reading produces what they froze; they are kept — the *behaviour*
  they pin (enum constants, bodies, `values()`, an empty enum) is right under
  the entry point that ran them — and the same four programs are in the corpus a
  second time with `public class T` declared first, which both entry points
  agree on.

  The count is twelve, not four. Replaying every record through
  `java T.java` on `openjdk 21.0.12` — rather than reading the corpus for an
  `enum` keyword — finds eight more that predate the check the same way, each
  declaring a plain `class` first: the constructor-and-initializer-order records
  (`class Par`, `class Bse`, `class Tel`, `class Up`, `class Blk`, `class
  Seeded`) and the two `getClass()` ones (`class Named`, `class B`). All twelve
  were re-verified through `javac T.java && java -cp . T`, the entry point that
  captured them, and all twelve still produce exactly what they froze; what they
  do not have is a `public class T`-first twin, which the four `enum` ones do.
  The whole corpus was replayed against the same JDK at the same time: no record
  diverges from the reference under the entry point it was captured through, and
  no frozen expectation carries a pre-JDK-19 `Double.toString` rendering.
- **`String.format` uses the root locale, always.** javars has no locale model:
  `%,d` groups with `,` and `%,.2f` separates with `.` whatever
  `Locale.getDefault()` is. The reference agrees on this machine (`en_US`) and
  disagrees under another — `java -Duser.language=de -Duser.country=DE` renders
  `String.format("%,d", 1234567)` as `1.234.567` where javars keeps
  `1,234,567`. javars accepts no `-D` option, so a program cannot ask for the
  other behaviour; the gap is only reachable by changing the machine's locale.

  Four frozen records depend on it — the `%,d`, `%e|%E`, `%.0f,%.0f,%.3f` and
  `%08.2f` cases — measured by replaying the whole corpus through
  `java -Duser.language=tr -Duser.country=TR`, where those four and only those
  four change (`1.234.567`, `1,234568e+03`, `-1,500`, `00003,50`). They were
  captured under `en_US`, which happens to agree with the root locale, so they
  are correct today; a re-capture on a machine set to another locale would have
  frozen the wrong separators. Both harnesses now pin the oracle to
  `Locale.ROOT` (`-Duser.language= -Duser.country=`) and *measure* that the pin
  took, for the same reason they measure the `Double.toString` version. The
  locale of the machine is therefore no longer an input to either.
  `toUpperCase`/`toLowerCase` do not need the pin: they are locale-sensitive in
  Java (the Turkish `i`/`İ`), but javars models only the root mapping and no
  frozen record exercises the difference.
  This entry previously claimed that "a class-instance handle, an enum, a record
  and a modeled JDK type all report correctly" from `getClass().getName()`.
  Half of that was false: only the *user* shapes reported. Measured on
  `openjdk 21.0.12`, `new ArrayList<>().getClass().getName()`,
  `"s".getClass().getName()` and `((Object) 1).getClass().getName()` each
  printed the empty string here against `java.util.ArrayList`,
  `java.lang.String` and `java.lang.Integer` there — `getClass()` answered from
  the virtual-dispatch builtin, which names only user instances, while
  `binary_name` (reached only from the `ClassCastException` message) already
  knew every one of those answers. The two share one path now, so a modeled JDK
  type, the private collection classes (`ImmutableCollections$List12`,
  `Arrays$ArrayList`, `ArrayList$SubList`), and arrays all report the JDK's own
  spelling. An array's descriptor comes from the receiver's *static* type, since
  its element type is erased at runtime — so `getClass()` on a value whose
  static type javars could not infer to be an array still answers the empty
  string, and `getSimpleName()` of one decodes the descriptor back
  (`[I` → `int[]`).
- **A `ClassCastException` message drops the module-and-loader clause for a user
  class, and a cast javars cannot decide passes through.** Reference casts *are*
  checked (see "Checked reference casts" under "Implemented"), with two bounded
  gaps. Java appends a parenthetical naming each class's module and loader, and
  for a user class that clause is not even a property of the program — it is a
  property of how the JVM was *launched*. Measured on `openjdk 21.0.12`, one
  source file, one cast:

  ```
  java CC.java          … (CC$A is in unnamed module of loader
                            com.sun.tools.javac.launcher.Main$MemoryClassLoader @5e25a92e; …)
  javac CC.java && java -cp . CC
                        … (CC$A is in unnamed module of loader 'app'; …)
  ```

  An identity hash that changes per run, and a loader name that changes per
  entry point. javars has a counterpart for neither, so the message ends after
  `class X cannot be cast to class Y`; between two `java.lang` types, where the
  clause is the fixed `are in module java.base of loader 'bootstrap'`, the whole
  message is exact. The head is exact in every case, nested classes included —
  `class CC$A cannot be cast to class java.lang.String`.

  The second gap: a value whose class javars erases — an array (element type
  gone), a collection, a lambda whose target type the compiler could not
  name — passes any cast rather than inventing a failure, so `(String)
  anIntArray` succeeds where Java throws. A lambda converted to a known
  functional interface is an instance of that interface and its
  superinterfaces for `instanceof` and a cast, and a failing cast names its
  hidden class up to the address (`class T$$Lambda cannot be cast to class
  T$Other`, where Java prints `T$$Lambda/0x…`).
- **A `float` reaching `String.format` through a *non-literal* format string
  prints its `double` form under `%s`.** `String.format` is the one place a
  `float` argument splits by conversion — `%s` wants `Float.toString`, `%f` and
  `%e` want the widened `double` — so the compiler scans the format string to
  see which slots are text conversions. When the format is not a literal there is
  nothing to scan, and the numeric conversions are kept exact at the cost of
  `%s`. Every literal format string, which is what programs write, is exact on
  both sides. The same gap narrows the conversion type check: an argument whose
  static type the compiler could not infer is classified from its runtime value,
  which reads every integer as `Integer` and every float as `Double` — such an
  argument still throws exactly where Java throws, but a `Long`/`Float`/
  `Character` one names the wrong class in the detail message.
- **Floating `/` routes through a builtin.** Statically-integral division keeps
  the native op pair (`Div` + `TruncInt`) so the JIT can trace it; a floating
  operand routes through `JDIV`, because Java floating division is IEEE-754
  (`x / 0.0` is a signed infinity, `0.0 / 0.0` is NaN) where the native op
  yields `Undef`. An operand whose static type is unknown — an untyped lambda
  parameter, an erased `Supplier<Integer>.get()` — routes through `JDIV_DYN`,
  which reads the runtime values: two integral values divide integrally and a
  zero divisor is `ArithmeticException`, so `IntStream.range(0, 3).map(i -> i /
  2)` is `0, 0, 1` as in Java. It relies on a `double` never being held as an
  integral value, which is why a `DoubleStream` widens its elements on entry
  and after every stage that produces them (`DoubleStream.of(4, 3)` holds `4.0`
  and `3.0`).
- **32-bit `int` wrapping needs a statically known `int` type.** An arithmetic
  operation whose operands are *statically* `int` (or the `byte`/`short` that
  promote to it) wraps at 32 bits exactly like Java — literals, `int` locals,
  parameters, fields, array elements, `int`-returning methods, `Integer.parseInt`,
  and `Math.abs`/`max`/`min` of `int` arguments all qualify, and so do the
  compound forms (`x *= k`, `x++`, `a[i] += k`, `obj.f -= k`). `long` stays
  64-bit. When an operand's static type cannot be determined the operation keeps
  fusevm's 64-bit result, so an overflow there still differs from Java. The wrap
  is a native `Shl 32; Shr 32` pair rather than a builtin, so hot integer loops
  keep their JIT trace.
- ~~**Uninitialized locals are unbound**~~ — fixed: `int n;
  System.out.println(n);` printed `null` and exited 0; it is now refused with
  `javac`'s `variable n might not have been initialized` (see "Definite
  assignment" under "Implemented").
- **`NullPointerException` detail messages drop the provenance clause.** Java's
  "helpful NPE" names the *bytecode local slot* of the null reference — `Cannot
  read field "x" because "<local4>" is null` — which javars cannot reproduce: it
  has no `javac` slot numbering. javars keeps the operation half of the wording
  and ends there (`Cannot read field "x" because the receiver is null`). The
  exception *class* is right, so `catch (NullPointerException e)` behaves
  identically; only `e.getMessage()`/`e.toString()` text differs. A method call
  on a null user-class receiver reports the first field access that fails inside
  the callee rather than Java's `Cannot invoke "P.get()"`, and a `null`
  `synchronized` monitor says `Cannot enter synchronized block because the
  monitor is null` where Java names the expression it came from.

  "Keeps the operation half of the wording" holds for a field read, a field
  assignment, an array element and an array length, and it is *not* true of
  three sites, each measured on `openjdk 21.0.12`:

  | program | JDK 21 | javars |
  | --- | --- | --- |
  | `((Supplier) null).get()` | `Cannot invoke "java.util.function.Supplier.get()" because …` | `Cannot invoke a functional interface method because the target is null` |
  | `for (int v : (List<Integer>) null)` | `Cannot invoke "java.util.List.iterator()" because …` | `Cannot iterate over a null reference` |
  | `((List) null).add(1)` | `Cannot invoke "java.util.List.add(Object)" because …` | `Cannot invoke "add()" because the receiver is null` |

  Those three sentences are javars's own, not a truncation of Java's. Two more
  are truncations that lose more than the provenance clause: a `String` method
  omits the erased parameter list Java prints (`Cannot invoke
  "String.substring()"` against Java's `"String.substring(int)"`), and a
  receiver whose static type is `Object` is still named `String`
  (`((Object) null).hashCode()` reports `"String.hashCode()"` where Java reports
  `"Object.hashCode()"`). All five need the compiler to hand the receiver's
  static type and the callee's erased signature to the raising site, which it
  does not do today.
- **An immutable collection's `null` query throws with `requireNonNull`'s
  message, not the JDK's helpful NPE, for three receiver shapes.**
  `List.of(…)`/`Set.of(…)`/`Map.of(…)` reject a `null` they are *asked about* as
  well as one they are built from — `List.of(1, 2).contains(null)` throws rather
  than answering `false` — and javars now raises the same
  `NullPointerException` at the same point. The message matches exactly wherever
  the JDK itself reaches the query through `Objects.requireNonNull`, which is
  every `List.of` receiver and the `SetN`/`MapN` shapes: both say `null`. Where
  the JDK instead reaches an `equals`/`hashCode` call on the null itself, its
  helpful NPE names the internal frame variable, and javars still says `null`.
  Measured on `openjdk 21.0.12`:

  | program | JDK 21 `getMessage()` | javars |
  | --- | --- | --- |
  | `Set.of(1, 2).contains(null)` | `Cannot invoke "Object.equals(Object)" because "o" is null` | `null` |
  | `Map.of("a", 1).containsKey(null)` | `Cannot invoke "Object.equals(Object)" because "o" is null` | `null` |
  | `Map.of("a", 1, "b", 2).get(null)` | `Cannot invoke "Object.hashCode()" because "pk" is null` | `null` |
  | `Set.of(1, 2, 3).contains(null)` | `null` | `null` |
  | `List.of(1, 2).contains(null)` | `null` | `null` |

  This is the helpful-NPE gap above, reached through a collection: the text names
  a slot in `java.util.ImmutableCollections`, and reproducing it would mean
  hard-coding another JDK's internal frame variable names. The class and the
  control flow are exact, which is what a `catch` observes.
- **`Arrays.copyOfRange` with a `from` outside the source omits the message
  text.** Java's bounds check for that case happens inside `System.arraycopy`,
  whose message names the element type — `arraycopy: source index -1 out of
  bounds for int[3]` on `openjdk 21.0.12`. javars erases element types at
  runtime, so it raises the right class (`ArrayIndexOutOfBoundsException`) with
  no detail message rather than inventing a type name. The two checks
  `copyOfRange` performs itself are exact: a reversed range is
  `IllegalArgumentException: 2 > 1`, and a negative length to `copyOf` is
  `NegativeArraySizeException: -1`.
- ~~**An enhanced `for` over a collection iterates a snapshot, so structurally
  modifying it does not raise `ConcurrentModificationException`.**~~ —
  implemented for the collections javars keeps a modification token for. The
  loop reads a `List` live and tests `cursor != size` the way `ArrayList`'s
  iterator does, and checks the token before each element: a `List`'s
  `modCount`, a `Set`'s or `Map`'s size (which also covers a
  `keySet()`/`values()`/`entrySet()` loop, taken from the map behind the view).
  Because the size stands in for `modCount` on a set or map, a loop that removes
  one element and adds another is not detected. `LinkedList`, `ArrayDeque` and
  `PriorityQueue` are modeled by the same list shape as `ArrayList`, so a loop
  that shrinks one of them past its cursor follows `ArrayList`'s rule where the
  JDK's own iterator differs (`LinkedList` ends the loop, `ArrayDeque` keeps
  walking). The compute family of a `HashMap`/`TreeMap` (`computeIfAbsent`,
  `compute`, `computeIfPresent`, `merge`) raises the same exception when the
  function it ran changed the map's size, which is how a memoizing recursive
  `computeIfAbsent` is reported.
- ~~**Unboxing a `null` wrapper yields `null` instead of throwing.**~~ —
  implemented. Every unboxing conversion of a wrapper-typed source — an
  assignment, argument or `return` into a primitive slot, an arithmetic,
  relational or unary operand, `==` against a primitive, an `if`/`while`/`for`/
  `?:` condition, and `&&`/`||` — goes through `JUNBOX_NONNULL`, which raises
  `NullPointerException` on `null`, as the `intValue()` call `javac` emits does.
  A source erasure left untyped (`int v = map.get(k)`) unboxes as the target's
  wrapper, which is the cast `javac` inserts. The message keeps the operation
  half (`Cannot invoke "java.lang.Integer.intValue()"`) and, like every modeled
  null dereference, not the JVM's provenance clause (`because "<local1>" is
  null`): javars has no javac slot numbering. `==` between two wrappers still
  compares references and does not unbox. `++`/`--` and a compound assignment
  on a wrapper local, field, `static` or array element unbox the same way, run
  at the primitive type (an `Integer` wraps at 32 bits), and rebox through the
  `valueOf` cache, so two `Integer`s stepped to 1001 are distinct objects.
  The right operand of a compound assignment into a primitive target unboxes
  the same way (JLS 15.26.2), so `Integer n = null; w += n;` throws where it
  used to leave `w` unchanged; a `String +=` takes it as `"null"`.
- ~~**`Double.parseDouble` rejects a hexadecimal literal.**~~ — implemented.
  `Double.parseDouble`/`valueOf` and `Float.parseFloat`/`valueOf` accept the
  hex form (`"0x1.8p1"` is 3.0) and the source accepts the hexadecimal
  floating-point literal (`0x1p-3`, `0x.8P0f`), both through one
  correctly-rounded conversion (`lexer::hex_float`) that rounds once, half to
  even, straight to 53 or 24 bits, with gradual underflow. `Double.toHexString`/
  `Float.toHexString` render the same notation.
- **The identity hash is javars's heap handle, not the JVM's.** It shows in
  `Object.hashCode()` and in the `@<hash>` half of the default `toString()`.
  Java's number is not reproducible either — it differs between runs of the same
  program — so no deterministic program can print it, and the properties one
  *can* rely on hold here: stable within a run, equal for equal references,
  different for the objects a `HashMap`/`HashSet` has to keep apart.
- **A lambda's own `toString()` is a marker, not Java's.** Java renders one as
  `Class$$Lambda/0x…@<identity hash>`, which is neither reproducible nor stable
  across JVM runs; javars prints `<lambda>@<handle>`. Printing a lambda is not
  something a deterministic program does, so this only shows up if you ask for it.
  An explicit `r.toString()` answers that same string, and `hashCode()`/
  `equals` are `Object`'s identity ones; all three used to run the lambda's
  body instead, so `r.toString()` of a `Runnable` was `null`.
- **`Arrays.asList(o)` spreads a lone array whose static type is not an
  array.** Java's varargs spreads a *reference* array (`String[]` → a
  3-element list) but not a primitive one (`int[]` → a 1-element
  `List<int[]>`), and the choice is a static one. An argument statically a
  primitive array is kept whole (`List.of`, `Set.of`, `Stream.of` and
  `Arrays.asList` alike); one held in an `Object` is not, because an array's
  element type is erased at run time: `Object arr = new int[]{1, 2};
  Arrays.asList(arr).size()` is `1` in Java and `2` here. Measured on
  `openjdk 21.0.12.1`.
- **A lambda's result type is its interface's erasure when no type argument
  names it.** `Supplier<Integer> s` and a user `Gen<Integer> g` type `s.get()`
  and `g.get()` as `Integer` (see "Generics" under "Implemented"), but a
  raw `Supplier` declares `Object get()` after erasure, so its result is
  untyped until a cast names it. Division recovers the type at run time (see
  the `/` entry above).

## What the harnesses cannot see

Every entry above is a divergence somebody *found*. This section is the other
half: what the three harnesses are structurally incapable of reporting, so that
a gap's absence from this file is not mistaken for evidence that it does not
exist. Each row is a property of the harness's own construction, not a bug in
it.

The three are `tests/parity.rs` (replays the frozen corpus, no JDK needed),
`scripts/capture-parity.sh` (writes the corpus from a real JDK), and
`src/bin/parity_fuzz.rs` (generates programs and diffs the two live).

| Harness | Cannot report | Why |
| --- | --- | --- |
| all three | **stderr text** | Every comparison reads stdout only (`parity.rs` `run`, the capture script's `2>/dev/null`, `RunOut { stdout, ok }`). A stack trace, a `printStackTrace()`, or an uncaught throwable's report is invisible unless the program catches it and prints the message itself. |
| all three | **the exit *code*** | Only "exited 0 or not" survives (`status.success()`, `rc != 0`). Java's `System.exit(3)` versus `System.exit(1)` is one bit here. |
| all three | **`javac` diagnostics** | No harness compares a rejection *message*. The capture script drops a program `javac` refuses; the fuzzer counts it a skip; the corpus can only hold programs that ran. Every "javars: cannot find symbol" wording in this file was checked by hand. |
| all three | **anything needing a JVM flag** | The launcher is invoked with the source file and (for the oracle) the locale pin. No `-ea`, no `-g`, no `-Xss`, no `--enable-preview`, no classpath beyond the working directory. |
| all three | **more than one source file** | One `T.java` per run. Packages, imports of a second unit, and split compilation are unreachable by construction. |
| all three | **stdin** | The fuzzer nulls it, and the capture script's `java` inherits the loop's stdin — which is the programs file itself — so a corpus record must not read `System.in`. Reading stdin is pinned by the `run_stdin` tests in `tests/eval.rs` instead, with expectations measured on openjdk 27. |
| `parity.rs` + capture | **empty output** | A record is written only when stdout is non-empty, and the replay asserts a frozen string, so "prints nothing" cannot be frozen as the expected answer. |
| `parity.rs` + capture | **a non-zero exit** | Rejected at capture time. An uncaught exception's exit status is therefore never frozen. |
| `parity.rs` + capture | **trailing blank lines** | `$(...)` strips them and the script puts exactly one back, so the number of trailing newlines is pinned to 1 for every record. |
| `parity.rs` + capture | **a multi-line program** | The two halves decode the record's *program* field differently. `capture-parity.sh` expands `\n` to a newline before writing `T.java` (`perl -pe 's/\\n/\n/g'`), while `parity.rs` `run` writes `src` verbatim — so a program containing `\n` compiles under the capture and reaches `javac` as a literal backslash-n under the replay. The script will happily emit such a record, and it then fails the replay it was captured for. No record has ever contained one (checked: 0 of the 323 that predate round 7), so the convention is single-line programs, and every round-7 addition was rewritten onto one line rather than relying on it. Making the two agree means changing the capture script, which is measurement infrastructure and out of scope for the round that found it; it is noted here rather than patched alongside the work it measures. |
| `parity.rs` | **the JDK's source-launcher rule** | It replays through `javars T.java`, which is `javac` + `java T` (see the entry above), while the capture script's second entry point is the JDK's real `java T.java`. Four records predate the check that the two agree; they declare an `enum` first, so a real JDK runs the enum and prints nothing where the record says otherwise. The gate rejects any new record of that shape. |
| fuzzer | **a mutual timeout** | A program both sides hang on yields `ok=false` and empty stdout on both, which `differs` reads as agreement. |
| fuzzer | **generator-visible axes only** | A divergence has to be *generated* to be found. The pool is one `public class T` with a fixed set of support classes; anything not in a generator is not tested, and the honest way to find those is this table rather than a clean sweep. Two were found this way: no probe rendered a user `toString()` through a collection (closed by the `render` mode), and no probe put a heap element in a collection at all — every element was an `Integer` or a `String`, which javars compares structurally, so the whole `equals` axis was invisible (closed by the `equals` mode). |
| fuzzer | **non-determinism it pins away** | Identity hashes, `HashSet` iteration of user objects, and lambda `toString` are kept out of the generators on purpose, because they have no reproducible answer. That is correct, and it also means those three are permanently the hand-checked kind. |
