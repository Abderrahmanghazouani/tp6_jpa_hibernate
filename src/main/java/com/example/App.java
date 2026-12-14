package com.example;

import com.example.service.ReservationServiceImpl;

import javax.persistence.EntityManagerFactory;
import javax.persistence.Persistence;

/** Lance les 3 scenarios du TP et affiche un resume a la fin (apres les logs SQL). */
public class App {

    private static final StringBuilder RESUME = new StringBuilder();

    private static void log(String ligne) {
        System.out.println(ligne);
        RESUME.append(ligne).append(System.lineSeparator());
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("net.bytebuddy.experimental", "true");
        EntityManagerFactory emf = Persistence.createEntityManagerFactory("reservationPU");
        ReservationServiceImpl service = new ReservationServiceImpl(emf);

        log("\n===== 1. Conflit concurrent (etape 6) : TX2 ecrit avec une version perimee =====");
        ConcurrentReservationSimulator.run(service, App::log);

        log("\n===== 2. Strategie de retry (etapes 8-9) =====");
        ConcurrentReservationWithRetry.run(service, App::log);

        log("\n===== 3. Concurrence reelle : 5 threads modifient la meme reservation =====");
        VraieConcurrenceSimulator.sansRetry(emf, 5, App::log);
        VraieConcurrenceSimulator.avecRetry(emf, 5, App::log);

        emf.close();
        System.out.println();
        System.out.println("################ RESUME DE L'EXECUTION ################");
        System.out.print(RESUME);
    }
}
