package com.example.service;

import com.example.model.Reservation;

import javax.persistence.EntityManager;
import javax.persistence.EntityManagerFactory;
import javax.persistence.OptimisticLockException;
import javax.persistence.RollbackException;
import java.util.List;

public class ReservationServiceImpl implements ReservationService {

    private final EntityManagerFactory emf;

    public ReservationServiceImpl(EntityManagerFactory emf) {
        this.emf = emf;
    }

    @Override
    public Reservation creerReservation(Reservation reservation) {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            em.persist(reservation);
            em.getTransaction().commit();
            return reservation;
        } finally {
            em.close();
        }
    }

    /**
     * Modifie une reservation DETACHEE (lue dans une transaction precedente).
     *
     * Correction par rapport a l'enonce : em.find() relit toujours la DERNIERE version en base ;
     * si on se contente de recopier les champs, la transaction 2 ecrase silencieusement la
     * transaction 1 (lost update) et aucune exception n'est levee.
     * Il faut donc comparer la version connue par l'appelant avec la version en base
     * (c'est ce que fait aussi em.merge() sur une entite detachee versionnee).
     */
    @Override
    public Reservation modifierReservation(Reservation reservation) {
        EntityManager em = emf.createEntityManager();
        try {
            em.getTransaction().begin();
            Reservation managed = em.find(Reservation.class, reservation.getId());
            if (managed == null) {
                throw new IllegalArgumentException("Reservation non trouvee");
            }
            if (managed.getVersion() != reservation.getVersion()) {
                throw new OptimisticLockException(
                        "Conflit : version lue = " + reservation.getVersion()
                                + ", version en base = " + managed.getVersion(), null, managed);
            }
            managed.setSalle(reservation.getSalle());
            managed.setDateDebut(reservation.getDateDebut());
            managed.setDateFin(reservation.getDateFin());
            // UPDATE reservations SET ..., version = v+1 WHERE id = ? AND version = v
            em.getTransaction().commit();
            return managed;
        } catch (RollbackException e) {
            // conflit detecte par la base au commit (UPDATE ... WHERE version = ? -> 0 ligne)
            if (e.getCause() instanceof OptimisticLockException) {
                throw (OptimisticLockException) e.getCause();
            }
            throw e;
        } catch (RuntimeException e) {
            if (em.getTransaction().isActive()) {
                em.getTransaction().rollback();
            }
            throw e;
        } finally {
            em.close();
        }
    }

    @Override
    public Reservation trouverParId(Long id) {
        EntityManager em = emf.createEntityManager();
        try {
            return em.find(Reservation.class, id);
        } finally {
            em.close();
        }
    }

    @Override
    public List<Reservation> listerReservations() {
        EntityManager em = emf.createEntityManager();
        try {
            return em.createQuery("SELECT r FROM Reservation r ORDER BY r.id", Reservation.class).getResultList();
        } finally {
            em.close();
        }
    }
}
