import java.util.*; import java.util.function.*;
public class T {
  sealed interface Shape permits Circle, Sq {} record Circle(double r) implements Shape {} record Sq(double s) implements Shape {}
  enum Op implements IntBinaryOperator { ADD { public int applyAsInt(int a, int b) { return a + b; } }, MUL { public int applyAsInt(int a, int b) { return a * b; } } }
  static abstract class Animal implements Comparable<Animal> { abstract String snd(); public int compareTo(Animal o) { return snd().compareTo(o.snd()); } } static class Dog extends Animal { String snd() { return "woof"; } }
  static <E extends Enum<E>> E parse(Class<E> c, String s) { return Enum.valueOf(c, s); }
  static <T> T make(Supplier<T> s) { return s.get(); }
  public static void main(String[] a) {
    System.out.println(new Circle(1).getClass().getSuperclass() + " " + Op.ADD.getDeclaringClass() + " " + Op.class.isEnum() + " " + Shape.class.isInterface() + " " + Dog.class.getSuperclass().getSimpleName() + " " + Animal.class.getInterfaces().length);
    System.out.println(Number.class.isInstance(3) + " " + Comparable.class.isAssignableFrom(String.class) + " " + Object.class.isInstance("x") + " " + int.class.isPrimitive() + " " + int.class + " " + int[].class.getSimpleName() + " " + String[].class.getName());
    System.out.println(parse(Op.class, "MUL").applyAsInt(3, 4)); for (Op o : Op.class.getEnumConstants()) System.out.print(o + " "); System.out.println();
    Map<Class<?>, String> m = new LinkedHashMap<>(); m.put(String.class, "s"); m.put(Integer.class, "i"); System.out.println(m.get("a".getClass()) + m.get(Integer.valueOf(1).getClass()) + " " + m);
    System.out.println(String.class.cast("q") + " " + Integer.class.getSimpleName() + " " + Integer.class.getPackageName() + " " + Dog.class.getName() + " " + Dog.class.getEnclosingClass() + " " + Dog.class.getTypeName() + " " + Dog.class.getCanonicalName());
  }
}
