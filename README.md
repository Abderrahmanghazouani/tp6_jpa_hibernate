# TP 6 : conflit de réservation concurrent et verrouillage optimiste avec `@Version`

**Étudiant :** Abderrahman Ghazouani. **Cours :** Hibernate & JPA (JEE).

## 1. Objectif

Ce TP montre comment JPA/Hibernate **détecte les modifications concurrentes** d'une même réservation grâce au **verrouillage optimiste** (`@Version`) :

- on simule un conflit : deux transactions lisent la même version, et la seconde écrit avec une version périmée ;
- on observe l'`OptimisticLockException` et le SQL `UPDATE ... WHERE id = ? AND version = ?` ;
- on met en place une **stratégie de retry** : recharger la dernière version, puis réappliquer la modification ;
- on teste avec une **vraie concurrence** : 5 threads, chacun avec son propre `EntityManager`.

## 2. Technologies

- Java 17, Maven (`com.example:reservation-locking`).
- JPA 2.2, Hibernate 5.6.15.Final, H2 1.4.200 en mémoire, JUnit 5.

> L'énoncé utilise Hibernate 5.4.30 ; la version 5.6.15 a la même API et fonctionne sur les JDK 17 et plus.
>
> L'URL H2 contient `LOCK_TIMEOUT=10000`. Quand plusieurs threads modifient la même ligne, chacun attend ainsi que l'autre ait validé, au lieu d'échouer sur un délai de verrou.

## 3. Structure du projet

```
jpa_tp6/
└── src
    ├── main/java/com/example
    │   ├── model/Reservation.java                 # @Version private int version
    │   ├── service/ReservationService(.java|Impl) # CRUD + controle de version
    │   ├── ConcurrentReservationSimulator.java    # etape 6 : conflit TX1 / TX2
    │   ├── ReservationRetryHandler.java           # etape 8 : retry (rechargement + re-application)
    │   ├── ConcurrentReservationWithRetry.java    # etape 9 : meme scenario avec retry
    │   ├── VraieConcurrenceSimulator.java         # 5 threads, avec et sans retry
    │   └── App.java                               # lance tout + resume
    └── test/java/com/example/OptimisticLockingTest.java   # 6 tests
```

## 4. Étapes réalisées

### Étapes 1 à 4 : projet, `persistence.xml` et entité versionnée

```java
@Version
private int version;   // 0 a la creation, +1 a chaque UPDATE (gere par Hibernate)
```

### Étape 5 : le service, avec une correction importante de l'énoncé

Dans l'énoncé, `modifierReservation()` recharge la réservation avec `em.find()`, puis recopie les champs. Or `em.find()` lit **toujours la dernière version** en base. La version périmée de la transaction 2 n'est donc **jamais comparée** : la transaction 2 **écrase silencieusement** la transaction 1, et aucune exception n'est levée. C'est un *lost update*, exactement ce que `@Version` doit empêcher.

**Correction :** on compare la version connue par l'appelant avec la version en base (c'est aussi ce que fait `em.merge()` sur une entité détachée versionnée) :

```java
Reservation managed = em.find(Reservation.class, reservation.getId());
if (managed.getVersion() != reservation.getVersion()) {
    throw new OptimisticLockException("Conflit : version lue = " + reservation.getVersion()
            + ", version en base = " + managed.getVersion(), null, managed);
}
```

Si deux transactions sont réellement ouvertes en même temps, la base détecte aussi le conflit au `commit()`. L'`UPDATE ... WHERE version = ?` ne modifie alors aucune ligne, et Hibernate lève une `RollbackException` dont la cause est une `OptimisticLockException`.

![Contrôle de version dans le service](screenshots/01-service-verification-version.jpg)

### Étapes 6 et 7 : simulation et analyse du conflit

- TX1 et TX2 lisent la réservation en version 0.
- TX1 change la salle en « Salle B » : la version passe à 1.
- TX2 tente « Salle C » avec la version 0 : `OptimisticLockException`.
- L'état final reste « Salle B » en version 1 : il n'y a **pas de lost update**.

![SQL : UPDATE ... WHERE id=? AND version=?](screenshots/02-sql-update-where-version.jpg)

### Étape 8 : le retry, avec une deuxième correction de l'énoncé

Après un conflit, le retry de l'énoncé recharge la réservation puis fait `reservation.setSalle(reservation.getSalle())`. Il réapplique donc la valeur **lue en base**, et la modification voulue par l'utilisateur (« Salle C ») est perdue.

**Correction :** la modification est mémorisée (`Consumer<Reservation>`) et **réappliquée sur la dernière version** à chaque tentative. Le nombre de tentatives est limité, avec un petit délai d'attente croissant entre elles :

```java
} catch (OptimisticLockException e) {
    courante = service.trouverParId(id);   // derniere version
    modification.accept(courante);         // on re-applique NOTRE changement
}
```

### Étape 9 : test du retry

TX2 finit par réussir après 1 conflit, et la salle vaut bien « Salle C », en version 2.

### Bonus : une vraie concurrence avec 5 threads

Une `CyclicBarrier` garantit que les 5 threads lisent tous la version 0 avant d'écrire.

| Scénario | Succès | Conflits | Version finale |
|---|---|---|---|
| Sans retry | **1** | **4** `OptimisticLockException` | 1 |
| Avec retry | **5** | 10 conflits résolus par rechargement | **5** |

![Résultats de App](screenshots/03-resultats-app.jpg)

## 5. Tests JUnit (6/6)

| Test | Ce qui est vérifié |
|---|---|
| `laVersionCommenceA0EtEstIncrementeeAChaqueModification` | 0, puis 1, puis 2 |
| `uneVersionPerimeeDeclencheOptimisticLockException` | TX2 est refusée et la valeur de TX1 est conservée |
| `deuxTransactionsOuvertesEnMemeTemps_laDeuxiemeEchoueAuCommit` | Deux `EntityManager` ouverts en même temps : `RollbackException` causée par une `OptimisticLockException` |
| `leRetryRechargeEtReappliqueLaModificationVoulue` | « Salle C » est bien appliquée, en version 2, après 1 conflit |
| `sansRetryUnSeulThreadGagne` | 1 succès et 4 conflits |
| `avecRetryToutesLesEcrituresAboutissent` | 5 succès, version finale 5 |

![Tests Maven](screenshots/04-tests-maven.jpg)

## 6. Lancer le projet

```bash
mvn clean test
mvn compile exec:java     # com.example.App
```

## 7. Résumé pour le QCM

- **Verrouillage optimiste** : on suppose que les conflits sont rares. On ne pose **aucun verrou** en lecture ; le conflit est **détecté à l'écriture**. Cela passe mieux à l'échelle et évite les deadlocks, mais il faut gérer l'exception.
- **`@Version`** : le type peut être `int`, `Integer`, `long`, `Long`, `short` ou `Timestamp`. Il n'y en a **qu'un par entité**, et il est géré par le fournisseur : on ne le modifie jamais à la main.
- **SQL généré** : `UPDATE ... SET ..., version = ? WHERE id = ? AND version = ?` (nouvelle valeur v+1, ancienne valeur v). Si 0 ligne est modifiée, Hibernate lève une `StaleObjectStateException`, convertie en JPA en **`OptimisticLockException`**. Au `commit()`, elle arrive enveloppée dans une `RollbackException`.
- **`em.find()` lit toujours l'état actuel.** Pour détecter un conflit avec une entité **détachée**, il faut comparer sa version, ou utiliser `em.merge()`, qui vérifie la version.
- **Verrouillage pessimiste** : `em.find(Reservation.class, id, LockModeType.PESSIMISTIC_WRITE)` produit un `SELECT ... FOR UPDATE`. La ligne est bloquée jusqu'au commit. C'est adapté quand les conflits sont **fréquents**, mais il y a un risque d'attente et de deadlock.
- **`LockModeType`** : `OPTIMISTIC`, `OPTIMISTIC_FORCE_INCREMENT`, `PESSIMISTIC_READ`, `PESSIMISTIC_WRITE`, `PESSIMISTIC_FORCE_INCREMENT`.
- **Gérer un conflit** : recharger, réappliquer, réessayer avec un nombre maximal de tentatives et un délai d'attente, ou bien informer l'utilisateur et lui proposer de recharger.
- **Bonnes pratiques** : des transactions courtes, ne pas garder longtemps des entités en mémoire, et tester des scénarios concurrents.
