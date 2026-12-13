package fr.citizen.personnage.server;

import fr.citizen.personnage.data.SkinData;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Iterator;
import java.util.concurrent.CompletableFuture;

/** Vérification des skins personnalisés reçus et téléchargement d'un skin depuis un lien (joueurs sans le mod). */
public final class SkinsServeur {
    private SkinsServeur() {}

    /** Taille maximale d'un fichier téléchargé. */
    private static final int TELECHARGEMENT_MAX = 1024 * 1024;

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(8))
            .build();

    /** Résultat : le skin nettoyé, ou un message d'erreur. */
    public record Resultat(@Nullable SkinData skin, @Nullable String erreur) {
        static Resultat ok(SkinData s) {
            return new Resultat(s, null);
        }

        static Resultat erreur(String e) {
            return new Resultat(null, e);
        }
    }

    /**
     * Vérifie que l'image est un PNG 64x64 et la réenregistre proprement
     * (aucune donnée cachée n'est gardée ni renvoyée aux autres joueurs).
     */
    public static Resultat nettoyer(byte[] octets, boolean fin) {
        if (octets == null || octets.length == 0) return Resultat.erreur("Aucune image reçue.");
        if (octets.length > TELECHARGEMENT_MAX) return Resultat.erreur("Image trop lourde (1 Mo maximum).");
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(octets))) {
            Iterator<ImageReader> lecteurs = ImageIO.getImageReaders(in);
            if (!lecteurs.hasNext()) return Resultat.erreur("Ce fichier n'est pas une image PNG.");
            ImageReader lecteur = lecteurs.next();
            try {
                lecteur.setInput(in, true, true);
                int l = lecteur.getWidth(0), h = lecteur.getHeight(0);
                if (l == 64 && h == 32) {
                    return Resultat.erreur("Ce skin est à l'ancien format 64×32 : il faut un skin 64×64.");
                }
                if (l != 64 || h != 64) {
                    return Resultat.erreur("Un skin doit faire 64×64 pixels (celui-ci fait " + l + "×" + h + ").");
                }
                BufferedImage src = lecteur.read(0);
                BufferedImage img = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
                img.getGraphics().drawImage(src, 0, 0, null);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(img, "png", out);
                byte[] png = out.toByteArray();
                if (png.length > SkinData.TAILLE_MAX) return Resultat.erreur("Image trop lourde.");
                return Resultat.ok(new SkinData(png, fin));
            } finally {
                lecteur.dispose();
            }
        } catch (Exception e) {
            return Resultat.erreur("Image illisible : utilise un skin PNG 64×64.");
        }
    }

    /**
     * Transforme les liens courants en lien direct vers l'image :
     * page NameMC « namemc.com/skin/… » → image « s.namemc.com/i/….png ».
     */
    public static String lienDirect(String lien) {
        String l = lien.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("^https?://(?:[a-z]+\\.)?namemc\\.com/skin/([0-9a-fA-F]+)", java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(l);
        if (m.find()) return "https://s.namemc.com/i/" + m.group(1) + ".png";
        return l;
    }

    /** Télécharge un skin (hors du thread serveur). */
    public static CompletableFuture<Resultat> telecharger(String lien, boolean fin) {
        String url = lienDirect(lien);
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            return CompletableFuture.completedFuture(Resultat.erreur("Lien invalide."));
        }
        String schema = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        if (!schema.equals("http") && !schema.equals("https") || uri.getHost() == null) {
            return CompletableFuture.completedFuture(Resultat.erreur("Le lien doit commencer par http:// ou https://"));
        }
        HttpRequest req = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", "CitizenPersonnage")
                .GET().build();
        return HTTP.sendAsync(req, HttpResponse.BodyHandlers.ofInputStream()).thenApply(rep -> {
            if (rep.statusCode() != 200) {
                try (InputStream ignore = rep.body()) {
                    // fermeture
                } catch (Exception ignored) {
                }
                return Resultat.erreur("Le lien ne répond pas (erreur " + rep.statusCode() + ").");
            }
            try (InputStream in = rep.body()) {
                byte[] octets = in.readNBytes(TELECHARGEMENT_MAX + 1);
                if (octets.length > TELECHARGEMENT_MAX) return Resultat.erreur("Image trop lourde (1 Mo maximum).");
                return nettoyer(octets, fin);
            } catch (Exception e) {
                return Resultat.erreur("Téléchargement impossible.");
            }
        }).exceptionally(t -> Resultat.erreur("Téléchargement impossible : vérifie le lien."));
    }
}
