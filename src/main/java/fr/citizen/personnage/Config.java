package fr.citizen.personnage;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Configuration serveur (fichier serverconfig/citizenpersonnage-server.toml du monde). */
public final class Config {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue NOM_AU_DESSUS_DE_LA_TETE;
    public static final ModConfigSpec.BooleanValue NOM_DANS_TAB;
    public static final ModConfigSpec.BooleanValue NOMS_UNIQUES;
    public static final ModConfigSpec.ConfigValue<String> MESSAGE_RECENSEMENT;
    public static final ModConfigSpec.IntValue MAX_STAFF;
    public static final ModConfigSpec.IntValue RESOLUTION_MAX_SKIN_PERSO;
    public static final ModConfigSpec.IntValue MAX_AUTORISE;
    public static final ModConfigSpec.BooleanValue MODIFICATION_SKIN;
    public static final ModConfigSpec.BooleanValue INVENTAIRE_PAR_PERSONNAGE;

    static {
        ModConfigSpec.Builder b = new ModConfigSpec.Builder();
        b.push("personnage");
        NOM_AU_DESSUS_DE_LA_TETE = b
                .comment("Affiche le prénom + nom du personnage au-dessus de la tête et dans le chat.",
                        "Mettre false si un autre mod (ex. Citizen Noms) gère déjà les noms.")
                .define("nomAuDessusDeLaTete", true);
        NOM_DANS_TAB = b
                .comment("Remplace aussi le pseudo dans la liste Tab (laisser false si Citizen Tab gère la liste).")
                .define("nomDansTab", false);
        NOMS_UNIQUES = b
                .comment("Refuse deux personnages avec exactement le même prénom et nom.")
                .define("nomsUniques", true);
        MAX_STAFF = b
                .comment("Nombre maximum de personnages pour le staff (OP niveau 2 ou plus).",
                        "1 = le staff n'a qu'un personnage comme tout le monde.")
                .defineInRange("maxPersonnagesStaff", 5, 1, 20);
        MAX_AUTORISE = b
                .comment("Nombre maximum de personnages par défaut pour un joueur autorisé avec /cperso autoriser <joueur>.")
                .defineInRange("maxPersonnagesAutorises", 3, 2, 20);
        MODIFICATION_SKIN = b
                .comment("Les joueurs peuvent changer l'apparence de leur personnage avec /personnage skin",
                        "(catalogue, leur propre skin, ou un skin perso depuis un fichier PNG ou un lien). Le staff OP peut toujours.")
                .define("modificationSkin", true);
        RESOLUTION_MAX_SKIN_PERSO = b
                .comment("Taille maximale des skins perso envoyés par fichier ou par lien : 64, 128, 256, 512 ou 1024.",
                        "1024 = skins HD acceptés. Une valeur plus basse limite ce que chaque joueur télécharge en se connectant.")
                .defineInRange("resolutionMaxSkinPerso", 1024, 64, 1024);
        INVENTAIRE_PAR_PERSONNAGE = b
                .comment("Chaque personnage a son propre inventaire (armure et main secondaire comprises) et son propre coffre de l'Ender.")
                .define("inventaireParPersonnage", true);
        MESSAGE_RECENSEMENT = b
                .comment("Message affiché une fois le personnage créé.")
                .define("messageRecensement",
                        "Ton personnage est prêt ! Rends-toi maintenant au bureau du recensement pour te faire recenser.");
        b.pop();
        SPEC = b.build();
    }

    /** Lecture sans risque (la config serveur n'est pas encore chargée pendant les premiers instants côté client). */
    public static boolean lire(ModConfigSpec.BooleanValue v, boolean defaut) {
        try {
            return v.get();
        } catch (IllegalStateException e) {
            return defaut;
        }
    }

    private Config() {}
}
