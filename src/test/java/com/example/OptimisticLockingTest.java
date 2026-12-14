package com.example;

import com.example.model.Reservation;
import com.example.service.ReservationService;
import com.example.service.ReservationServiceImpl;
import org.junit.jupiter.api.*;

import javax.persistence.*;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class OptimisticLockingTest {

    static EntityManagerFactory emf;
    static ReservationService service;

    @BeforeAll
    static void init() {
        System.setProperty("net.bytebuddy.experimental", "true");
        emf = Persistence.createEntityManagerFactory("reservationPU");
        service = new ReservationServiceImpl(emf);
    }

    @AfterAll
    static void close() {
        emf.close();
    }

    private Reservation nouvelle() {
        return service.creerReservation(new Reservation("Salle A",
                LocalDateTime.now().plusDays(1), LocalDateTime.now().plusDays(1).plusHours(2)));
    }

    @Test
    void laVersionCommenceA0EtEstIncrementeeAChaqueModification() {
        Reservation r = nouvelle();
        assertEquals(0, r.getVersion());
        r.setSalle("Salle B");
        assertEquals(1, service.modifierReservation(r).getVersion());
        Reservation relue = service.trouverParId(r.getId());
        relue.setSalle("Salle C");
        assertEquals(2, service.modifierReservation(relue).getVersion());
    }

    @Test
    void uneVersionPerimeeDeclencheOptimisticLockException() {
        Reservation r = nouvelle();
        Reservation tx1 = service.trouverParId(r.getId());
        Reservation tx2 = service.trouverParId(r.getId());
        tx1.setSalle("Salle B");
        service.modifierReservation(tx1);

        tx2.setSalle("Salle C");
        assertThrows(OptimisticLockException.class, () -> service.modifierReservation(tx2));
        assertEquals("Salle B", service.trouverParId(r.getId()).getSalle(), "pas de lost update");
    }

    @Test
    void deuxTransactionsOuvertesEnMemeTemps_laDeuxiemeEchoueAuCommit() {
        Reservation r = nouvelle();
        EntityManager em1 = emf.createEntityManager();
        EntityManager em2 = emf.createEntityManager();
        try {
            em1.getTransaction().begin();
            em2.getTransaction().begin();
            Reservation r1 = em1.find(Reservation.class, r.getId());
            Reservation r2 = em2.find(Reservation.class, r.getId());
            r1.setSalle("Salle X");
            r2.setSalle("Salle Y");
            em1.getTransaction().commit();                              // version 0 -> 1
            RollbackException ex = assertThrows(RollbackException.class, () -> em2.getTransaction().commit());
            assertInstanceOf(OptimisticLockException.class, ex.getCause());
        } finally {
            if (em2.getTransaction().isActive()) em2.getTransaction().rollback();
            em1.close();
            em2.close();
        }
        Reservation finale = service.trouverParId(r.getId());
        assertEquals("Salle X", finale.getSalle());
        assertEquals(1, finale.getVersion());
    }

    @Test
    void leRetryRechargeEtReappliqueLaModificationVoulue() {
        Reservation r = nouvelle();
        Reservation tx1 = service.trouverParId(r.getId());
        Reservation tx2 = service.trouverParId(r.getId());
        tx1.setSalle("Salle B");
        service.modifierReservation(tx1);

        ReservationRetryHandler handler = new ReservationRetryHandler(service);
        tx2.setSalle("Salle C");
        Reservation ok = handler.modifierAvecRetry(tx2);
        assertEquals("Salle C", ok.getSalle(), "la modification de TX2 n'est pas perdue");
        assertEquals(2, ok.getVersion());
        assertEquals(1, handler.getDernierNombreDeConflits());
    }

    @Test
    void sansRetryUnSeulThreadGagne() throws Exception {
        int[] res = VraieConcurrenceSimulator.sansRetry(emf, 5, s -> {});
        assertEquals(1, res[0], "succes");
        assertEquals(4, res[1], "OptimisticLockException");
        assertEquals(1, res[2], "version finale");
    }

    @Test
    void avecRetryToutesLesEcrituresAboutissent() throws Exception {
        int[] res = VraieConcurrenceSimulator.avecRetry(emf, 5, s -> {});
        assertEquals(5, res[0], "succes");
        assertTrue(res[1] >= 4, "au moins 4 conflits resolus");
        assertEquals(5, res[2], "chaque ecriture a incremente la version");
    }
}
