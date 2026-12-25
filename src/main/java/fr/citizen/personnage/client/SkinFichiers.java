package fr.citizen.personnage.client;

import com.mojang.blaze3d.platform.NativeImage;
import fr.citizen.personnage.data.Resolution;
import fr.citizen.personnage.data.SkinData;
import fr.citizen.personnage.server.SkinsServeur;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/** Lecture d'un skin depuis un fichier PNG ou un lien (côté joueur). */
final class SkinFichiers {
    private SkinFichiers() {}

    private static final int TAILLE_MAX = 4 * 1024 * 1024;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    /** Erreur lisible par le joueur. */
    static final class Erreur extends RuntimeException {
        Erreur(String message) {
            super(message, null, false, false);
        }
    }

    /** Vérifie l'image (skin carré de 64x64 à 1024x1024). Le serveur la réenregistre ensuite proprement. */
    static SkinData lire(byte[] octets, boolean fin) {
        if (octets.length == 0) throw new Erreur("Fichier vide.");
        if (octets.length > TAILLE_MAX) throw new Erreur("Image trop lourde (4 Mo maximum).");
        try (NativeImage img = NativeImage.read(new ByteArrayInputStream(octets))) {
            int l = img.getWidth(), h = img.getHeight();
            if (!Resolution.valide(l, h)) throw new Erreur(Resolution.erreur(l, h, Resolution.MAX));
            // Le PNG d'origine est en général bien plus léger qu'un PNG réenregistré par le jeu.
            byte[] png = estPng(octets) && octets.length <= SkinData.TAILLE_MAX ? octets : img.asByteArray();
            if (png.length > SkinData.TAILLE_MAX) throw new Erreur("Image trop lourde (2 Mo maximum).");
            return new SkinData(png, fin);
        } catch (Erreur e) {
            throw e;
        } catch (Exception e) {
            throw new Erreur("Ce n'est pas une image PNG lisible.");
        }
    }

    static SkinData lireFichier(Path fichier, boolean fin) {
        try {
            if (!Files.isRegularFile(fichier)) throw new Erreur("Fichier introuvable.");
            if (Files.size(fichier) > TAILLE_MAX) throw new Erreur("Image trop lourde (4 Mo maximum).");
            return lire(Files.readAllBytes(fichier), fin);
        } catch (Erreur e) {
            throw e;
        } catch (Exception e) {
            throw new Erreur("Impossible de lire ce fichier.");
        }
    }

    /** Télécharge l'image du lien (hors du thread du jeu). Les erreurs sont des {@link Erreur}. */
    static CompletableFuture<byte[]> telecharger(String lien) {
        String url = SkinsServeur.lienDirect(lien);
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.failedFuture(new Erreur("Lien invalide."));
        }
        String schema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!schema.equals("http") && !schema.equals("https") || uri.getHost() == null) {
            return CompletableFuture.failedFuture(new Erreur("Le lien doit commencer par http:// ou https://"));
        }
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "CitizenPersonnage")
                .GET().build();
        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofInputStream()).thenApply(rep -> {
            try (InputStream in = rep.body()) {
                if (rep.statusCode() != 200) throw new Erreur("Le lien ne répond pas (erreur " + rep.statusCode() + ").");
                byte[] octets = in.readNBytes(TAILLE_MAX + 1);
                if (octets.length > TAILLE_MAX) throw new Erreur("Image trop lourde (4 Mo maximum).");
                return octets;
            } catch (Erreur e) {
                throw e;
            } catch (Exception e) {
                throw new Erreur("Téléchargement impossible.");
            }
        });
    }

    private static boolean estPng(byte[] o) {
        return o.length > 8 && (o[0] & 0xFF) == 0x89 && o[1] == 'P' && o[2] == 'N' && o[3] == 'G';
    }

    /** Message à afficher pour une erreur venant d'un CompletableFuture. */
    static String message(Throwable t) {
        while (t instanceof CompletionException && t.getCause() != null) t = t.getCause();
        return t instanceof Erreur ? t.getMessage() : "Téléchargement impossible : vérifie le lien.";
    }
}
