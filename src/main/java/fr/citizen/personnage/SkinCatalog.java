package fr.citizen.personnage;

/**
 * Catalogue des skins du mod : assets/citizenpersonnage/textures/skins/s0001.png, s0002.png…
 * Le nombre est compté au démarrage : pour ajouter des skins (64×64 à 1024×1024), il suffit de
 * déposer les fichiers suivants (s2001.png, s2002.png…) dans ce dossier et de recompiler.
 */
public final class SkinCatalog {
    public static final int COUNT = compter();

    private SkinCatalog() {}

    private static int compter() {
        int n = 0;
        while (n < 9999 && SkinCatalog.class.getResource(
                String.format("/assets/citizenpersonnage/textures/skins/s%04d.png", n + 1)) != null) {
            n++;
        }
        return Math.max(n, 1);
    }
}
