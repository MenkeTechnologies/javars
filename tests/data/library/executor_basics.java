import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
public class T {
  public static void main(String[] args) throws Exception {
    ExecutorService ex = Executors.newFixedThreadPool(4);
    List<Future<Integer>> fs = new ArrayList<>();
    for (int i = 0; i < 5; i++) { final int n = i; fs.add(ex.submit(() -> n * n)); }
    int s = 0; for (Future<Integer> f : fs) s += f.get(); System.out.println(s);
    ex.shutdown(); System.out.println(ex.awaitTermination(1, TimeUnit.SECONDS) + " " + ex.isShutdown());
    ConcurrentHashMap<String, Integer> m = new ConcurrentHashMap<>(); m.merge("a", 1, Integer::sum); m.merge("a", 1, Integer::sum); m.putIfAbsent("b", 7); System.out.println(m);
    CompletableFuture<String> cf = CompletableFuture.supplyAsync(() -> 21).thenApply(x -> x * 2).thenApply(x -> "v" + x); System.out.println(cf.get() + cf.join());
    AtomicReference<String> r = new AtomicReference<>("x"); r.set("y"); System.out.println(r.get());
    CountDownLatch l = new CountDownLatch(2); new Thread(l::countDown).start(); new Thread(l::countDown).start(); l.await(); System.out.println(l.getCount());
  }
}
