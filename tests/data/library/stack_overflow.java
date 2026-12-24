import java.util.*;
public class T { static int d = 0; static int f(int n) { d++; return f(n + 1) + 1; } static long fact(int n) { return n <= 1 ? 1 : n * fact(n - 1); }
  static class Node { Node next; public String toString() { return "N" + next; } }
  public static void main(String[] a) { try { f(0); } catch (StackOverflowError e) { System.out.println("SO " + (d > 1000) + " " + e.getMessage() + " " + (e instanceof VirtualMachineError)); } System.out.println(fact(15)); try { f(0); } catch (Error e) { System.out.println(e); } finally { System.out.println("fin"); } } }
