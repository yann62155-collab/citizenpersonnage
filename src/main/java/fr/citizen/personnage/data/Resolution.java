package fr.citizen.personnage.data;

/** Tailles de skin acceptées : carrées, de 64×64 (classique) à 1024×1024 (HD). */
public final class Resolution {
    private Resolution() {}

    public static final int MIN = 64;
    public static final int MAX = 1024;

    /** 64, 128, 256, 512 ou 1024, en carré. */
    public static boolean valide(int largeur, int hauteur) {
        return largeur == hauteur && largeur >= MIN && largeur <= MAX && Integer.bitCount(largeur) == 1;
    }

    public static String erreur(int largeur, int hauteur, int max) {
        if (largeur == 64 && hauteur == 32) return "Ancien format 64×32 : il faut un skin carré (64×64 à " + max + "×" + max + ").";
        return "Un skin doit être carré : 64×64, 128×128, 256×256, 512×512 ou 1024×1024"
                + (max < MAX ? " (maximum " + max + "×" + max + " sur ce serveur)" : "")
                + ". Celui-ci fait " + largeur + "×" + hauteur + ".";
    }
}
