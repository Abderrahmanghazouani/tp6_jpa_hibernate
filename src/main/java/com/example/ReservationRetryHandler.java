package com.example;

import com.example.model.Reservation;
import com.example.service.ReservationService;

import javax.persistence.OptimisticLockException;
import java.util.function.Consumer;

/**
 * Strategie de resolution : en cas de conflit, on RECHARGE la derniere version
 * puis on RE-APPLIQUE la modification voulue, avec un nombre maximal de tentatives.
 *
 * Correction par rapport a l'enonce : apres rechargement, l'enonce faisait
 * reservation.setSalle(reservation.getSalle()), ce qui re-applique la valeur DE LA BASE
 * et perd la modification de l'utilisateur. Ici la modification est memorisee (Consumer).
 */
public class ReservationRetryHandler {

    public static final int MAX_RETRIES = 3;

    private final ReservationService service;
    private final int maxRetries;
    private int dernierNombreDeConflits;

    public ReservationRetryHandler(ReservationService service) {
        this(service, MAX_RETRIES);
    }

    public ReservationRetryHandler(ReservationService service, int maxRetries) {
        this.service = service;
        this.maxRetries = maxRetries;
    }

    /** Version de l'enonce : on re-applique salle et dates de l'objet passe en parametre. */
    public Reservation modifierAvecRetry(Reservation reservation) {
        String salle = reservation.getSalle();
        var debut = reservation.getDateDebut();
        var fin = reservation.getDateFin();
        return modifierAvecRetry(reservation, r -> {
            r.setSalle(salle);
            r.setDateDebut(debut);
            r.setDateFin(fin);
        });
    }

    public Reservation modifierAvecRetry(Reservation reservation, Consumer<Reservation> modification) {
        dernierNombreDeConflits = 0;
        Reservation courante = reservation;
        modification.accept(courante);
        while (true) {
            try {
                return service.modifierReservation(courante);
            } catch (OptimisticLockException e) {
                dernierNombreDeConflits++;
                if (dernierNombreDeConflits >= maxRetries) {
                    throw new OptimisticLockException("Echec apres " + maxRetries + " tentatives", e);
                }
                System.out.println("Conflit detecte, nouvelle tentative " + dernierNombreDeConflits
                        + " (rechargement de la derniere version)");
                courante = service.trouverParId(reservation.getId());   // derniere version
                modification.accept(courante);                           // on re-applique NOTRE changement
                pause(20L * dernierNombreDeConflits);                    // petit backoff
            }
        }
    }

    public int getDernierNombreDeConflits() {
        return dernierNombreDeConflits;
    }

    private static void pause(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
