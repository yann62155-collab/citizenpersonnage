package fr.citizen.personnage.data;

import fr.citizen.personnage.SkinCatalog;
import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.regex.Pattern;

/**
 * Personnage d'un joueur. Les numéros de skins sont stockés à partir de 0
 * (affichés à partir de 1 aux joueurs).
 */
public record Personnage(int tete, int corps, int jambes, String prenom, String nom) {

    /** Lettres (accents compris), espace, tiret, apostrophe ; 2 à 20 caractères, commence par une lettre. */
    private static final Pattern NOM_VALIDE = Pattern.compile("^\\p{L}[\\p{L}' \\-]{1,19}$");

    public static final StreamCodec<ByteBuf, Personnage> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Personnage::tete,
            ByteBufCodecs.VAR_INT, Personnage::corps,
            ByteBufCodecs.VAR_INT, Personnage::jambes,
            ByteBufCodecs.stringUtf8(64), Personnage::prenom,
            ByteBufCodecs.stringUtf8(64), Personnage::nom,
            Personnage::new);

    /** Valeur spéciale : le joueur garde le skin de son compte Minecraft (tête, corps et jambes = -1). */
    public static final int MON_SKIN = -1;

    /** Valeur spéciale : skin personnalisé (fichier PNG ou lien), rangé à part (voir {@link SkinData}). */
    public static final int PERSO = -2;

    public boolean monSkin() {
        return tete == MON_SKIN && corps == MON_SKIN && jambes == MON_SKIN;
    }

    public boolean perso() {
        return tete == PERSO && corps == PERSO && jambes == PERSO;
    }

    /** Même personnage avec une autre apparence. */
    public Personnage avecSkin(int t, int c, int j) {
        return new Personnage(t, c, j, prenom, nom);
    }

    public String descriptionSkin() {
        return monSkin() ? "son propre skin Minecraft"
                : perso() ? "skin personnalisé"
                : "tête " + (tete + 1) + ", corps " + (corps + 1) + ", jambes " + (jambes + 1);
    }

    public String nomComplet() {
        return prenom + " " + nom;
    }

    public String cleSkin() {
        return tete + "_" + corps + "_" + jambes;
    }

    public static boolean indexValide(int i) {
        return i >= 0 && i < SkinCatalog.COUNT;
    }

    public static boolean nomValide(String s) {
        return s != null && NOM_VALIDE.matcher(s).matches() && !s.endsWith(" ") && !s.contains("  ");
    }

    /** Met une majuscule à chaque mot : « jean-luc » → « Jean-Luc ». */
    public static String capitaliser(String s) {
        StringBuilder out = new StringBuilder(s.length());
        boolean debut = true;
        for (char c : s.trim().toCharArray()) {
            out.append(debut ? Character.toUpperCase(c) : c);
            debut = c == ' ' || c == '-' || c == '\'';
        }
        return out.toString();
    }

    /** Retourne null si tout est bon, sinon le message d'erreur à afficher. */
    public String verifier() {
        if (!monSkin() && !perso() && (!indexValide(tete) || !indexValide(corps) || !indexValide(jambes))) {
            return "Numéro de skin invalide (1 à " + SkinCatalog.COUNT + ").";
        }
        return verifierNoms();
    }

    @javax.annotation.Nullable
    public String verifierNoms() {
        if (!nomValide(prenom)) return "Prénom invalide : 2 à 20 lettres (accents, tiret et apostrophe autorisés).";
        if (!nomValide(nom)) return "Nom invalide : 2 à 20 lettres (accents, tiret et apostrophe autorisés).";
        return null;
    }

    public CompoundTag toTag() {
        CompoundTag t = new CompoundTag();
        t.putInt("tete", tete);
        t.putInt("corps", corps);
        t.putInt("jambes", jambes);
        t.putString("prenom", prenom);
        t.putString("nom", nom);
        return t;
    }

    public static Personnage fromTag(CompoundTag t) {
        return new Personnage(t.getInt("tete"), t.getInt("corps"), t.getInt("jambes"),
                t.getString("prenom"), t.getString("nom"));
    }
}
