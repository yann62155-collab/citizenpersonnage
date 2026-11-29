package fr.citizen.personnage.data;

import fr.citizen.personnage.CitizenPersonnage;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Sauvegarde de tous les personnages dans le monde (world/data/citizenpersonnage.dat) :
 * la liste des personnages de chaque joueur et celui qu'il joue, les joueurs autorisés
 * à avoir plusieurs personnages, et le point du bureau du recensement.
 */
public class PersonnageData extends SavedData {
    private static final String NOM_FICHIER = CitizenPersonnage.MODID;

    /** Personnages d'un joueur + index de celui qu'il joue actuellement. */
    public static final class Fiche {
        final List<Personnage> liste = new ArrayList<>();
        int actif;

        public List<Personnage> liste() {
            return Collections.unmodifiableList(liste);
        }

        public int actif() {
            return actif;
        }

        @Nullable
        public Personnage personnageActif() {
            if (liste.isEmpty()) return null;
            if (actif < 0 || actif >= liste.size()) actif = 0;
            return liste.get(actif);
        }
    }

    private final Map<UUID, Fiche> fiches = new HashMap<>();
    /** Joueurs autorisés par un admin → nombre maximum de personnages. */
    private final Map<UUID, Integer> autorises = new HashMap<>();
    @Nullable private PointRecensement recensement;

    public record PointRecensement(String dimension, double x, double y, double z, float yaw, float pitch) {
        CompoundTag toTag() {
            CompoundTag t = new CompoundTag();
            t.putString("dim", dimension);
            t.putDouble("x", x);
            t.putDouble("y", y);
            t.putDouble("z", z);
            t.putFloat("yaw", yaw);
            t.putFloat("pitch", pitch);
            return t;
        }

        static PointRecensement fromTag(CompoundTag t) {
            return new PointRecensement(t.getString("dim"), t.getDouble("x"), t.getDouble("y"), t.getDouble("z"),
                    t.getFloat("yaw"), t.getFloat("pitch"));
        }
    }

    public static final SavedData.Factory<PersonnageData> FACTORY =
            new SavedData.Factory<>(PersonnageData::new, PersonnageData::load, null);

    public static PersonnageData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(FACTORY, NOM_FICHIER);
    }

    public PersonnageData() {}

    public static PersonnageData load(CompoundTag tag, HolderLookup.Provider provider) {
        PersonnageData d = new PersonnageData();
        CompoundTag fiches = tag.getCompound("fiches");
        for (String key : fiches.getAllKeys()) {
            UUID uuid = uuid(key);
            if (uuid == null) continue;
            CompoundTag f = fiches.getCompound(key);
            Fiche fiche = new Fiche();
            ListTag liste = f.getList("liste", Tag.TAG_COMPOUND);
            for (int i = 0; i < liste.size(); i++) fiche.liste.add(Personnage.fromTag(liste.getCompound(i)));
            fiche.actif = f.getInt("actif");
            if (!fiche.liste.isEmpty()) d.fiches.put(uuid, fiche);
        }
        // Ancien format (version 1.0.0 : un seul personnage par joueur)
        CompoundTag anciens = tag.getCompound("personnages");
        for (String key : anciens.getAllKeys()) {
            UUID uuid = uuid(key);
            if (uuid == null || d.fiches.containsKey(uuid)) continue;
            Fiche fiche = new Fiche();
            fiche.liste.add(Personnage.fromTag(anciens.getCompound(key)));
            d.fiches.put(uuid, fiche);
        }
        CompoundTag aut = tag.getCompound("autorises");
        for (String key : aut.getAllKeys()) {
            UUID uuid = uuid(key);
            if (uuid != null) d.autorises.put(uuid, aut.getInt(key));
        }
        if (tag.contains("recensement")) {
            d.recensement = PointRecensement.fromTag(tag.getCompound("recensement"));
        }
        return d;
    }

    @Nullable
    private static UUID uuid(String s) {
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            CitizenPersonnage.LOGGER.warn("Entrée ignorée (UUID invalide) : {}", s);
            return null;
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag fichesTag = new CompoundTag();
        fiches.forEach((uuid, f) -> {
            CompoundTag t = new CompoundTag();
            ListTag liste = new ListTag();
            for (Personnage p : f.liste) liste.add(p.toTag());
            t.put("liste", liste);
            t.putInt("actif", f.actif);
            fichesTag.put(uuid.toString(), t);
        });
        tag.put("fiches", fichesTag);
        CompoundTag aut = new CompoundTag();
        autorises.forEach((uuid, max) -> aut.putInt(uuid.toString(), max));
        tag.put("autorises", aut);
        if (recensement != null) tag.put("recensement", recensement.toTag());
        return tag;
    }

    // ------------------------------------------------------------ personnages

    /** Personnage actuellement joué, ou null. */
    @Nullable
    public Personnage get(UUID uuid) {
        Fiche f = fiches.get(uuid);
        return f == null ? null : f.personnageActif();
    }

    @Nullable
    public Fiche fiche(UUID uuid) {
        return fiches.get(uuid);
    }

    public int nombre(UUID uuid) {
        Fiche f = fiches.get(uuid);
        return f == null ? 0 : f.liste.size();
    }

    /** Personnage actif de chaque joueur (ce que voient les autres). */
    public Map<UUID, Personnage> tous() {
        Map<UUID, Personnage> m = new HashMap<>();
        fiches.forEach((uuid, f) -> {
            Personnage p = f.personnageActif();
            if (p != null) m.put(uuid, p);
        });
        return m;
    }

    public int total() {
        int n = 0;
        for (Fiche f : fiches.values()) n += f.liste.size();
        return n;
    }

    /** Ajoute un personnage et le rend actif. */
    public void ajouter(UUID uuid, Personnage p) {
        Fiche f = fiches.computeIfAbsent(uuid, k -> new Fiche());
        f.liste.add(p);
        f.actif = f.liste.size() - 1;
        setDirty();
    }

    public boolean changerActif(UUID uuid, int index) {
        Fiche f = fiches.get(uuid);
        if (f == null || index < 0 || index >= f.liste.size()) return false;
        f.actif = index;
        setDirty();
        return true;
    }

    /** Supprime un personnage (jamais le dernier : utiliser {@link #remove} pour tout effacer). */
    public boolean supprimer(UUID uuid, int index) {
        Fiche f = fiches.get(uuid);
        if (f == null || f.liste.size() <= 1 || index < 0 || index >= f.liste.size()) return false;
        f.liste.remove(index);
        if (f.actif == index) f.actif = 0;
        else if (f.actif > index) f.actif--;
        setDirty();
        return true;
    }

    /** Efface tous les personnages du joueur. */
    public boolean remove(UUID uuid) {
        boolean ok = fiches.remove(uuid) != null;
        if (ok) setDirty();
        return ok;
    }

    /** Vrai si un personnage (de n'importe quel joueur) porte déjà ce prénom et ce nom. */
    public boolean nomPris(String prenom, String nom) {
        for (Fiche f : fiches.values()) {
            for (Personnage p : f.liste) {
                if (p.prenom().equalsIgnoreCase(prenom) && p.nom().equalsIgnoreCase(nom)) return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------ autorisations

    /** Nombre max de personnages donné par un admin, ou 0 si le joueur n'est pas autorisé. */
    public int maxAutorise(UUID uuid) {
        return autorises.getOrDefault(uuid, 0);
    }

    public void autoriser(UUID uuid, int max) {
        autorises.put(uuid, max);
        setDirty();
    }

    public boolean interdire(UUID uuid) {
        boolean ok = autorises.remove(uuid) != null;
        if (ok) setDirty();
        return ok;
    }

    public Map<UUID, Integer> autorises() {
        return Collections.unmodifiableMap(autorises);
    }

    // ------------------------------------------------------------- recensement

    @Nullable
    public PointRecensement recensement() {
        return recensement;
    }

    public void setRecensement(@Nullable PointRecensement point) {
        this.recensement = point;
        setDirty();
    }
}
