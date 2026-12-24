import java.util.*;
import java.util.concurrent.*;
public class T { public static void main(String[] a) {
  Map<String,Integer> m = new ConcurrentHashMap<>(); for (String s : "the cat the dog a cat the end".split(" ")) m.merge(s, 1, Integer::sum);
  System.out.println(m + " " + m.getOrDefault("zz", 0)); m.computeIfAbsent("q", k -> k.length()); m.compute("the", (k, v) -> v == null ? 1 : v + 1); System.out.println(m.get("the") + " " + m.size());
  List<String> l = new CopyOnWriteArrayList<>(List.of("a", "b")); for (String s : l) l.add(s + "x"); System.out.println(l);
  ConcurrentMap<Integer,String> cm = new ConcurrentSkipListMap<>(); cm.put(3,"c"); cm.put(1,"a"); System.out.println(cm);
  try { m.put(null, 1); } catch (NullPointerException e) { System.out.println("npe"); }
  Queue<Integer> q = new ConcurrentLinkedQueue<>(); q.add(1); q.offer(2); System.out.println(q.poll() + " " + q);
  BlockingQueue<Integer> bq = new LinkedBlockingQueue<>(); bq.offer(5); System.out.println(bq.poll()); 
}}
