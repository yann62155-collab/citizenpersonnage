package fr.citizen.personnage;

import net.neoforged.neoforge.common.ModConfigSpec;

/** Configuration serveur (fichier serverconfig/citizenpersonnage-server.toml du monde). */
public final class Config {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.BooleanValue NOM_AU_DESSUS_DE_LA_TETE;
    public static final ModConfigSpec.BooleanValue NOM_DANS_TAB;
    public static final ModConfigSpec.BooleanValue NOMS_UNIQUES;
    public static final ModConfigSpec.ConfigValue<String> MESSAGE_RECENSEMENT;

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
