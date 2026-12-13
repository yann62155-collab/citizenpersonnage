package fr.citizen.personnage.client;

import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.SkinData;

import javax.annotation.Nullable;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Personnages connus côté client (aucune classe graphique ici : sûr à appeler depuis le code commun côté client). */
public final class ClientCache {
    private ClientCache() {}

    static final Map<UUID, Personnage> PERSONNAGES = new ConcurrentHashMap<>();

    /** Skins personnalisés (fichier / lien) des joueurs. */
    static final Map<UUID, SkinData> SKINS = new ConcurrentHashMap<>();

    /** Skin personnalisé de l'aperçu en cours (utilisé si l'aperçu est un skin perso). */
    static volatile SkinData apercuSkin = SkinData.AUCUN;

    /** Aperçu en cours dans l'écran de création (appliqué au joueur local uniquement). */
    @Nullable static volatile Personnage apercu;

    @Nullable
    public static Personnage get(UUID uuid) {
        return PERSONNAGES.get(uuid);
    }
}
