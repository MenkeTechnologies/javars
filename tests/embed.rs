//! `javars::run_program`: stdout capture, stdin feeding, error reporting, and
//! isolation between concurrent runs.

use javars::run_program;

#[test]
fn captures_stdout_including_writers_over_system_out() {
    let src = r#"
import java.io.*;
public class Main {
    public static void main(String[] args) {
        System.out.println("hello");
        System.out.print(1 + 2);
        System.out.printf(" %s%n", "x");
        PrintWriter w = new PrintWriter(System.out);
        w.println("via writer");
        w.flush();
    }
}"#;
    assert_eq!(run_program(src, "").unwrap(), "hello\n3 x\nvia writer\n");
}

#[test]
fn input_is_system_in_for_scanner_and_buffered_reader() {
    let src = r#"
import java.util.*;
import java.io.*;
public class Main {
    public static void main(String[] args) throws IOException {
        Scanner sc = new Scanner(System.in);
        int n = sc.nextInt();
        int sum = 0;
        for (int i = 0; i < n; i++) sum += sc.nextInt();
        System.out.println("sum=" + sum);
        sc.nextLine();
        System.out.println(sc.nextLine().toUpperCase());
        System.out.println(sc.hasNextLine());
    }
}"#;
    assert_eq!(
        run_program(src, "3\n1 2 3\nshout\n").unwrap(),
        "sum=6\nSHOUT\nfalse\n"
    );

    let echo = r#"
import java.io.*;
public class Main {
    public static void main(String[] args) throws IOException {
        BufferedReader r = new BufferedReader(new InputStreamReader(System.in));
        String line;
        while ((line = r.readLine()) != null) System.out.println("> " + line);
    }
}"#;
    assert_eq!(run_program(echo, "a\nb").unwrap(), "> a\n> b\n");
}

#[test]
fn errors_and_exit_status() {
    let throws = r#"
public class Main {
    public static void main(String[] args) {
        System.out.println("before");
        throw new IllegalStateException("boom");
    }
}"#;
    let err = run_program(throws, "").unwrap_err();
    assert!(err.contains("boom"), "{err}");

    assert!(run_program("public class Main { void }", "").is_err());

    let exit = |code: i32| {
        format!(
            "public class Main {{ public static void main(String[] a) {{ \
             System.out.println(\"out\"); System.exit({code}); System.out.println(\"never\"); }} }}"
        )
    };
    assert_eq!(run_program(&exit(0), "").unwrap(), "out\n");
    assert!(run_program(&exit(3), "").unwrap_err().contains('3'));
}

#[test]
fn concurrent_runs_keep_their_own_output_and_input() {
    let src = r#"
import java.util.*;
public class Main {
    static int count = 0;
    public static void main(String[] args) {
        Scanner sc = new Scanner(System.in);
        String tag = sc.nextLine();
        for (int i = 0; i < 2000; i++) { count++; System.out.println(tag + i); }
        System.out.println(count);
    }
}"#;
    let handles: Vec<_> = ["a", "b", "c", "d"]
        .into_iter()
        .map(|tag| std::thread::spawn(move || (tag, run_program(src, tag).unwrap())))
        .collect();
    for h in handles {
        let (tag, out) = h.join().unwrap();
        let want: String = (0..2000).map(|i| format!("{tag}{i}\n")).collect::<String>() + "2000\n";
        assert_eq!(out, want, "run {tag}");
    }
}
