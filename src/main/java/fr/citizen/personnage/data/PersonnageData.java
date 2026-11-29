package fr.citizen.personnage.data;

import fr.citizen.personnage.CitizenPersonnage;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Sauvegarde de tous les personnages dans le monde
 * (world/data/citizenpersonnage.dat), plus le point du bureau du recensement.
 */
public class PersonnageData extends SavedData {
    private static final String NOM_FICHIER = CitizenPersonnage.MODID;

    private final Map<UUID, Personnage> personnages = new HashMap<>();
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
        CompoundTag liste = tag.getCompound("personnages");
        for (String key : liste.getAllKeys()) {
            try {
                d.personnages.put(UUID.fromString(key), Personnage.fromTag(liste.getCompound(key)));
            } catch (IllegalArgumentException e) {
                CitizenPersonnage.LOGGER.warn("Entrée de personnage ignorée (UUID invalide) : {}", key);
            }
        }
        if (tag.contains("recensement")) {
            d.recensement = PointRecensement.fromTag(tag.getCompound("recensement"));
        }
        return d;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider provider) {
        CompoundTag liste = new CompoundTag();
        personnages.forEach((uuid, p) -> liste.put(uuid.toString(), p.toTag()));
        tag.put("personnages", liste);
        if (recensement != null) tag.put("recensement", recensement.toTag());
        return tag;
    }

    @Nullable
    public Personnage get(UUID uuid) {
        return personnages.get(uuid);
    }

    public Map<UUID, Personnage> tous() {
        return Collections.unmodifiableMap(personnages);
    }

    public void set(UUID uuid, Personnage p) {
        personnages.put(uuid, p);
        setDirty();
    }

    public boolean remove(UUID uuid) {
        boolean ok = personnages.remove(uuid) != null;
        if (ok) setDirty();
        return ok;
    }

    public boolean nomPris(String prenom, String nom, UUID sauf) {
        for (Map.Entry<UUID, Personnage> e : personnages.entrySet()) {
            if (e.getKey().equals(sauf)) continue;
            Personnage p = e.getValue();
            if (p.prenom().equalsIgnoreCase(prenom) && p.nom().equalsIgnoreCase(nom)) return true;
        }
        return false;
    }

    @Nullable
    public PointRecensement recensement() {
        return recensement;
    }

    public void setRecensement(@Nullable PointRecensement point) {
        this.recensement = point;
        setDirty();
    }
}
