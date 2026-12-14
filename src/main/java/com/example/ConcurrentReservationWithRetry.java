package com.example;

import com.example.model.Reservation;
import com.example.service.ReservationService;
import com.example.service.ReservationServiceImpl;

import javax.persistence.EntityManagerFactory;
import javax.persistence.Persistence;
import java.time.LocalDateTime;

/** Etape 9 : meme scenario, mais la transaction 2 passe par le ReservationRetryHandler. */
public class ConcurrentReservationWithRetry {

    public static void main(String[] args) {
        System.setProperty("net.bytebuddy.experimental", "true");
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("reservationPU");
        try {
            run(new ReservationServiceImpl(emf), System.out::println);
        } finally {
            emf.close();
        }
    }

    static void run(ReservationService service, java.util.function.Consumer<String> out) {
        ReservationRetryHandler retryHandler = new ReservationRetryHandler(service);

        Reservation reservation = service.creerReservation(new Reservation("Salle A",
                LocalDateTime.now().plusDays(1), LocalDateTime.now().plusDays(1).plusHours(2)));

        Reservation tx1 = service.trouverParId(reservation.getId());
        Reservation tx2 = service.trouverParId(reservation.getId());

        tx1.setSalle("Salle B");
        service.modifierReservation(tx1);
        out.accept("Transaction 1 : modification reussie.");

        tx2.setSalle("Salle C");
        try {
            Reservation ok = retryHandler.modifierAvecRetry(tx2);
            out.accept("Transaction 2 : modification reussie apres " + retryHandler.getDernierNombreDeConflits()
                    + " conflit(s) -> " + ok);
        } catch (Exception e) {
            out.accept("Transaction 2 : echec apres retries - " + e.getMessage());
        }
    }
}
