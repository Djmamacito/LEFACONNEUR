package fr.drogiland.lefaconneur;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Connexion WebSocket vers le bot. Tout se passe hors du fil du serveur : aucun lag.
 * Reconnexion automatique, et file d'attente si le bot est injoignable.
 */
final class Lien implements WebSocket.Listener {
    private static final int FILE_MAX = 300;

    private final URI adresse;
    private final String secret;
    private final Consumer<JsonObject> recevoir;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ScheduledExecutorService planificateur = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "LeFaconneur-Lien");
        t.setDaemon(true);
        return t;
    });
    private final ConcurrentLinkedQueue<String> file = new ConcurrentLinkedQueue<>();
    private final StringBuilder tampon = new StringBuilder();

    private volatile WebSocket ws;
    private volatile boolean actif = true;
    private CompletableFuture<?> chaine = CompletableFuture.completedFuture(null);
    private int attente = 5;

    Lien(String adresse, String secret, Consumer<JsonObject> recevoir) {
        this.adresse = URI.create(adresse);
        this.secret = secret;
        this.recevoir = recevoir;
    }

    boolean estRelie() {
        return ws != null;
    }

    void repeter(Runnable tache, int secondes) {
        planificateur.scheduleAtFixedRate(() -> {
            try {
                tache.run();
            } catch (Throwable ignored) {
            }
        }, secondes, secondes, TimeUnit.SECONDS);
    }

    void demarrer() {
        planificateur.execute(this::connecter);
    }

    void arreter() {
        actif = false;
        WebSocket w = ws;
        if (w != null) {
            try {
                vider();
                chaine.get(3, TimeUnit.SECONDS);
                w.sendClose(WebSocket.NORMAL_CLOSURE, "arret").get(3, TimeUnit.SECONDS);
            } catch (Exception ignored) {
            }
        }
        planificateur.shutdownNow();
    }

    void envoyer(String texte) {
        file.add(texte);
        while (file.size() > FILE_MAX) file.poll();
        planificateur.execute(this::vider);
    }

    private synchronized void vider() {
        WebSocket w = ws;
        if (w == null) return;
        String texte;
        while ((texte = file.poll()) != null) {
            final String t = texte;
            chaine = chaine.thenCompose(v -> w.sendText(t, true)).exceptionally(e -> null);
        }
    }

    private void connecter() {
        if (!actif) return;
        client.newWebSocketBuilder()
                .header("Authorization", "Bearer " + secret)
                .connectTimeout(Duration.ofSeconds(10))
                .buildAsync(adresse, this)
                .whenComplete((w, erreur) -> {
                    if (erreur != null) {
                        LeFaconneur.LOG.warn("[LeFaconneur] Bot injoignable ({}), nouvel essai dans {} s.",
                                erreur.getMessage(), attente);
                        replanifier();
                    }
                });
    }

    private final java.util.concurrent.atomic.AtomicBoolean reconnexionPrevue = new java.util.concurrent.atomic.AtomicBoolean();

    /** Une seule reconnexion a la fois, meme si onError et onClose arrivent tous les deux. */
    private void replanifier() {
        ws = null;
        if (!actif || !reconnexionPrevue.compareAndSet(false, true)) return;
        planificateur.schedule(() -> {
            reconnexionPrevue.set(false);
            connecter();
        }, attente, TimeUnit.SECONDS);
        attente = Math.min(attente * 2, 60);
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        ws = webSocket;
        attente = 5;
        LeFaconneur.LOG.info("[LeFaconneur] Relie au bot Discord.");
        planificateur.execute(this::vider);
        webSocket.request(1);
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        tampon.append(data);
        if (last) {
            String texte = tampon.toString();
            tampon.setLength(0);
            try {
                recevoir.accept(JsonParser.parseString(texte).getAsJsonObject());
            } catch (Exception e) {
                LeFaconneur.LOG.warn("[LeFaconneur] Message du bot illisible.");
            }
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        LeFaconneur.LOG.warn("[LeFaconneur] Lien ferme ({}), reconnexion...", statusCode);
        replanifier();
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        LeFaconneur.LOG.warn("[LeFaconneur] Erreur de lien : {}", error.getMessage());
        replanifier();
    }
}
