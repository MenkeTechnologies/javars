import java.util.*; import java.util.concurrent.*; import java.util.function.*; import java.util.stream.*;
public class T {
  static int slow(int x) { try { Thread.sleep(5 * x); } catch (InterruptedException e) { throw new RuntimeException(e); } return x * x; }
  public static void main(String[] a) throws Exception {
    CompletableFuture<Integer> f = CompletableFuture.supplyAsync(() -> slow(3)).thenApply(x -> x + 1).thenCombine(CompletableFuture.supplyAsync(() -> slow(2)), Integer::sum); System.out.println(f.get());
    CompletableFuture<String> g = CompletableFuture.supplyAsync(() -> { if (true) throw new IllegalArgumentException("bad"); return "ok"; }); System.out.println(g.exceptionally(e -> e.getClass().getName() + ":" + e.getMessage()).join());
    try { g.join(); } catch (CompletionException e) { System.out.println(e.getMessage() + "|" + e.getCause().getMessage()); }
    try { g.get(); } catch (ExecutionException e) { System.out.println(e.getMessage()); }
    System.out.println(g.handle((v, e) -> v == null ? "handled" : v).join());
    List<CompletableFuture<Integer>> fs = IntStream.rangeClosed(1, 5).mapToObj(i -> CompletableFuture.supplyAsync(() -> slow(i))).collect(Collectors.toList());
    CompletableFuture<List<Integer>> all = CompletableFuture.allOf(fs.toArray(new CompletableFuture[0])).thenApply(v -> fs.stream().map(CompletableFuture::join).collect(Collectors.toList())); System.out.println(all.join());
    CompletableFuture.runAsync(() -> System.out.println("run")).thenRun(() -> System.out.println("then")).join();
    System.out.println(CompletableFuture.completedFuture(5).thenCompose(x -> CompletableFuture.supplyAsync(() -> x * 2)).join());
    CompletableFuture<String> m = new CompletableFuture<>(); new Thread(() -> m.complete("manual")).start(); System.out.println(m.get(1, TimeUnit.SECONDS) + m.isDone());
    try { new CompletableFuture<String>().get(10, TimeUnit.MILLISECONDS); } catch (TimeoutException e) { System.out.println("timeout " + e.getMessage()); }
    ExecutorService ex = Executors.newCachedThreadPool(); List<Callable<Integer>> cs = new ArrayList<>(); for (int i = 0; i < 4; i++) { final int n = i; cs.add(() -> slow(n)); } int t = 0; for (Future<Integer> x : ex.invokeAll(cs)) t += x.get(); System.out.println(t); System.out.println(ex.invokeAny(cs) >= 0); ex.shutdownNow();
    ScheduledExecutorService sch = Executors.newScheduledThreadPool(1); int[] c = {0}; ScheduledFuture<?> h = sch.scheduleAtFixedRate(() -> c[0]++, 0, 2, TimeUnit.MILLISECONDS); Thread.sleep(30); h.cancel(false); System.out.println(c[0] > 3); System.out.println(sch.schedule(() -> "late", 5, TimeUnit.MILLISECONDS).get()); sch.shutdown();
    ForkJoinPool pool = new ForkJoinPool(); class Fib extends RecursiveTask<Integer> { final int n; Fib(int n) { this.n = n; } protected Integer compute() { if (n < 2) return n; Fib x = new Fib(n - 1); x.fork(); return new Fib(n - 2).compute() + x.join(); } } System.out.println(pool.invoke(new Fib(12)));
    try (var vt = Executors.newVirtualThreadPerTaskExecutor()) { Future<String> z = vt.submit(() -> "virt"); System.out.println(z.get()); }
    g.whenComplete((v, e) -> System.out.println(v + " " + (e != null)));
  }
}
