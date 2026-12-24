public class T { int n = 4; void main() { System.out.println("inst " + n); helper(); } private void helper() { System.out.println(this.n * 2); } }
