package fr.citizen.personnage.api;

import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.PersonnageData;
import net.minecraft.server.MinecraftServer;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * API publique pour les autres mods Citizen (ex. pré-remplir le recensement de Citizen Economy).
 * Sans dépendance : les mêmes infos sont aussi dans les données persistantes du joueur,
 * clé « CitizenPersonnage » (prenom, nom, tete, corps, jambes).
 */
public final class PersonnageAPI {
    private PersonnageAPI() {}

    /** { prénom, nom } du personnage actuellement joué, ou null s'il n'a pas encore été créé. À appeler sur le thread serveur. */
    @Nullable
    public static String[] nom(MinecraftServer server, UUID joueur) {
        Personnage p = PersonnageData.get(server).get(joueur);
        return p == null ? null : new String[]{p.prenom(), p.nom()};
    }

    /** { prénom, nom } de chacun des personnages du joueur (staff / joueurs autorisés peuvent en avoir plusieurs). */
    public static java.util.List<String[]> tous(MinecraftServer server, UUID joueur) {
        PersonnageData.Fiche f = PersonnageData.get(server).fiche(joueur);
        java.util.List<String[]> out = new java.util.ArrayList<>();
        if (f != null) for (Personnage p : f.liste()) out.add(new String[]{p.prenom(), p.nom()});
        return out;
    }

    public static boolean aUnPersonnage(MinecraftServer server, UUID joueur) {
        return PersonnageData.get(server).get(joueur) != null;
    }
}
