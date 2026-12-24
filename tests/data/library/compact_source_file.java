import java.util.*;
record P(int x, int y) { double len() { return Math.sqrt(x * x + y * y); } }
enum C { R, G }
static final int K = 3;
int count = 0;
void bump() { count++; }
static <T> List<T> twice(T t) { return List.of(t, t); }
void main(String[] args) { bump(); bump(); IO.println(count + " " + K + " " + args.length); IO.println(new P(3, 4).len()); IO.print("x"); IO.println(); for (C c : C.values()) IO.println(c); IO.println(twice("q")); IO.println('c'); String l = IO.readln("name? "); IO.println(l); System.out.println(Stream.of(1, 2).map(i -> i * K).toList()); }
