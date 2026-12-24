import java.util.*; import java.util.concurrent.*; import java.util.concurrent.atomic.*; import java.util.concurrent.locks.*;
public class T {
  static class BoundedBuffer<E> { final Lock lock = new ReentrantLock(); final Condition notFull = lock.newCondition(), notEmpty = lock.newCondition(); final Object[] items = new Object[3]; int put, take, count;
    void put(E e) throws InterruptedException { lock.lock(); try { while (count == items.length) notFull.await(); items[put] = e; put = (put + 1) % items.length; count++; notEmpty.signal(); } finally { lock.unlock(); } }
    @SuppressWarnings("unchecked") E take() throws InterruptedException { lock.lock(); try { while (count == 0) notEmpty.await(); E e = (E) items[take]; take = (take + 1) % items.length; count--; notFull.signal(); return e; } finally { lock.unlock(); } } }
  static class Counter { private int n; synchronized void inc() { n++; } synchronized int get() { return n; } }
  public static void main(String[] a) throws Exception {
    BoundedBuffer<Integer> b = new BoundedBuffer<>(); long[] sum = {0};
    Thread p = new Thread(() -> { try { for (int i = 1; i <= 100; i++) b.put(i); b.put(-1); } catch (InterruptedException e) { } }, "producer");
    Thread c = new Thread(() -> { try { int v; while ((v = b.take()) != -1) sum[0] += v; } catch (InterruptedException e) { } });
    p.start(); c.start(); p.join(); c.join(); System.out.println(sum[0] + " " + p.getName() + " " + p.getState());
    Counter k = new Counter(); Thread[] ts = new Thread[4]; for (int i = 0; i < 4; i++) { ts[i] = new Thread(() -> { for (int j = 0; j < 500; j++) k.inc(); }); ts[i].start(); } for (Thread t : ts) t.join(); System.out.println(k.get());
    BlockingQueue<String> q = new LinkedBlockingQueue<>(2); Thread w = new Thread(() -> { try { for (String s : new String[]{"a","b","c","done"}) q.put(s); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }); w.start();
    String s; StringBuilder sb = new StringBuilder(); while (!(s = q.take()).equals("done")) sb.append(s); System.out.println(sb);
    CountDownLatch l = new CountDownLatch(3); ExecutorService ex = Executors.newFixedThreadPool(3); for (int i = 0; i < 3; i++) ex.submit(l::countDown); System.out.println(l.await(5, TimeUnit.SECONDS) + " " + l.getCount());
    CyclicBarrier bar = new CyclicBarrier(2, () -> System.out.println("barrier")); Future<Integer> f1 = ex.submit(() -> { bar.await(); return 1; }); Future<Integer> f2 = ex.submit(() -> { bar.await(); return 2; }); System.out.println(f1.get() + f2.get());
    Future<Integer> bad = ex.submit(() -> { if (true) throw new IllegalStateException("boom"); return 1; });
    try { bad.get(); } catch (ExecutionException e) { System.out.println(e.getMessage() + " | " + e.getCause()); }
    ex.shutdown(); System.out.println(ex.awaitTermination(1, TimeUnit.SECONDS) + " " + ex.isShutdown() + " " + ex.isTerminated());
    try { ex.submit(() -> 1); } catch (RejectedExecutionException e) { System.out.println("rejected"); }
    Thread sl = new Thread(() -> { try { Thread.sleep(10000); System.out.println("no"); } catch (InterruptedException e) { System.out.println("interrupted " + Thread.currentThread().isInterrupted()); } }); sl.start(); sl.interrupt(); sl.join();
    ReadWriteLock rw = new ReentrantReadWriteLock(); rw.readLock().lock(); rw.readLock().unlock(); rw.writeLock().lock(); rw.writeLock().unlock();
    Semaphore sem = new Semaphore(2); sem.acquire(); System.out.println(sem.availablePermits() + " " + sem.tryAcquire() + " " + sem.tryAcquire());
    AtomicReference<String> ar = new AtomicReference<>("x"); ar.updateAndGet(v -> v + "y"); System.out.println(ar.get() + ar.compareAndSet("zz", "q"));
    LongAdder ad = new LongAdder(); ad.add(5); ad.increment(); System.out.println(ad.sum());
  }
}
