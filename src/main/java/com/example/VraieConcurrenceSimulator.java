package com.example;

import com.example.model.Reservation;
import com.example.service.ReservationService;
import com.example.service.ReservationServiceImpl;

import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.OptimisticLockException;
import javax.persistence.Persistence;
import javax.persistence.RollbackException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Concurrence REELLE : plusieurs threads, chacun avec son propre EntityManager et sa transaction ouverte.
 * Le conflit est detecte par la base au commit : UPDATE ... WHERE id=? AND version=? -> 0 ligne.
 */
public class VraieConcurrenceSimulator {

    public static void main(String[] args) throws Exception {
        System.setProperty("net.bytebuddy.experimental", "true");
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("reservationPU");
        try {
            sansRetry(emf, 5, System.out::println);
            avecRetry(emf, 5, System.out::println);
        } finally {
            emf.close();
        }
    }

    private static Long creer(EntityManagerFactory emf) {
        return new ReservationServiceImpl(emf).creerReservation(new Reservation("Amphi",
                LocalDateTime.now().plusDays(2), LocalDateTime.now().plusDays(2).plusHours(3))).getId();
    }

    /** n threads lisent la version 0 en meme temps (barriere), puis ecrivent : 1 seul gagne. */
    public static int[] sansRetry(EntityManagerFactory emf, int n, Consumer<String> out) throws Exception {
        Long id = creer(emf);
        CyclicBarrier tousOntLu = new CyclicBarrier(n);
        AtomicInteger succes = new AtomicInteger();
        AtomicInteger conflits = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(n);
        for (int i = 1; i <= n; i++) {
            final String salle = "Salle T" + i;
            pool.submit(() -> {
                EntityManager em = emf.createEntityManager();
                try {
                    em.getTransaction().begin();
                    Reservation r = em.find(Reservation.class, id);   // tous lisent version 0
                    tousOntLu.await();
                    r.setSalle(salle);
                    em.getTransaction().commit();                     // un seul UPDATE trouve version 0
                    succes.incrementAndGet();
                } catch (RollbackException e) {
                    if (e.getCause() instanceof OptimisticLockException) conflits.incrementAndGet();
                    else throw e;
                } finally {
                    if (em.getTransaction().isActive()) em.getTransaction().rollback();
                    em.close();
                }
                return null;
            });
        }
        pool.shutdown();
        pool.awaitTermination(30, TimeUnit.SECONDS);
        Reservation fin = new ReservationServiceImpl(emf).trouverParId(id);
        out.accept("Sans retry : " + n + " threads -> " + succes.get() + " succes, " + conflits.get()
                + " OptimisticLockException | etat final " + fin);
        return new int[]{succes.get(), conflits.get(), fin.getVersion()};
    }

    /** Meme course, mais chaque thread passe par le ReservationRetryHandler : toutes les ecritures aboutissent. */
    public static int[] avecRetry(EntityManagerFactory emf, int n, Consumer<String> out) throws Exception {
        Long id = creer(emf);
        ReservationService service = new ReservationServiceImpl(emf);
        CyclicBarrier tousOntLu = new CyclicBarrier(n);
        AtomicInteger succes = new AtomicInteger();
        AtomicInteger conflitsResolus = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(n);
        List<Future<?>> futures = new CopyOnWriteArrayList<>();
        for (int i = 1; i <= n; i++) {
            final String salle = "Salle R" + i;
            futures.add(pool.submit(() -> {
                // dans une course a n threads, un thread perd au plus n-1 fois
                ReservationRetryHandler handler = new ReservationRetryHandler(service, n + 1);
                Reservation lue = service.trouverParId(id);
                tousOntLu.await();
                handler.modifierAvecRetry(lue, r -> r.setSalle(salle));
                succes.incrementAndGet();
                conflitsResolus.addAndGet(handler.getDernierNombreDeConflits());
                return null;
            }));
        }
        pool.shutdown();
        pool.awaitTermination(60, TimeUnit.SECONDS);
        for (Future<?> f : futures) f.get();
        Reservation fin = service.trouverParId(id);
        out.accept("Avec retry : " + n + " threads -> " + succes.get() + " succes, "
                + conflitsResolus.get() + " conflits resolus par rechargement | etat final " + fin);
        return new int[]{succes.get(), conflitsResolus.get(), fin.getVersion()};
    }
}
