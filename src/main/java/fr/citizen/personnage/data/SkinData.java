package fr.citizen.personnage.data;

import io.netty.buffer.ByteBuf;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.Arrays;

/**
 * Skin personnalisé d'un personnage (fichier PNG ou lien) : l'image PNG 64x64 et le modèle de bras.
 * Une image vide = pas de skin personnalisé.
 */
public record SkinData(byte[] png, boolean fin) {
    /** Taille maximale d'un skin envoyé (un PNG 64x64 fait en général moins de 10 Ko). */
    public static final int TAILLE_MAX = 65536;

    public static final SkinData AUCUN = new SkinData(new byte[0], false);

    public static final StreamCodec<ByteBuf, SkinData> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.byteArray(TAILLE_MAX), SkinData::png,
            ByteBufCodecs.BOOL, SkinData::fin,
            SkinData::new);

    public boolean vide() {
        return png == null || png.length == 0;
    }

    /** Identifiant du contenu (pour savoir si la texture doit être refaite). */
    public String cle() {
        return Arrays.hashCode(png) + "_" + png.length + (fin ? "_f" : "_l");
    }

    public void ecrire(CompoundTag t) {
        if (vide()) {
            t.remove("skinPng");
            t.remove("skinFin");
        } else {
            t.putByteArray("skinPng", png);
            t.putBoolean("skinFin", fin);
        }
    }

    public static SkinData lire(CompoundTag t) {
        if (!t.contains("skinPng")) return AUCUN;
        return new SkinData(t.getByteArray("skinPng"), t.getBoolean("skinFin"));
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SkinData s && s.fin == fin && Arrays.equals(s.png, png);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(png) * 31 + (fin ? 1 : 0);
    }
}
