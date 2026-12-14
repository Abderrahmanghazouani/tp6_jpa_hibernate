package com.example;

import com.example.model.Reservation;
import com.example.service.ReservationService;
import com.example.service.ReservationServiceImpl;

import javax.persistence.EntityManagerFactory;
import javax.persistence.OptimisticLockException;
import javax.persistence.Persistence;
import java.time.LocalDateTime;

/** Etape 6 : deux "transactions" lisent la meme reservation, la 2e ecrit avec une version perimee. */
public class ConcurrentReservationSimulator {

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
        Reservation reservation = new Reservation("Salle A",
                LocalDateTime.now().plusDays(1), LocalDateTime.now().plusDays(1).plusHours(2));
        reservation = service.creerReservation(reservation);
        out.accept("Creation : " + reservation);

        // Transaction 1 et transaction 2 lisent la meme reservation (version 0)
        Reservation tx1 = service.trouverParId(reservation.getId());
        Reservation tx2 = service.trouverParId(reservation.getId());
        out.accept("TX1 lit " + tx1 + " | TX2 lit " + tx2);

        tx1.setSalle("Salle B");
        Reservation apresTx1 = service.modifierReservation(tx1);
        out.accept("Transaction 1 : modification reussie -> " + apresTx1);

        try {
            tx2.setSalle("Salle C");
            service.modifierReservation(tx2);
            out.accept("Transaction 2 : modification reussie.");
        } catch (OptimisticLockException e) {
            out.accept("Transaction 2 : conflit detecte - " + e.getMessage());
        }
        out.accept("Etat final en base : " + service.trouverParId(reservation.getId()));
    }
}
