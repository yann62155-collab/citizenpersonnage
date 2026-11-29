package fr.citizen.personnage.client;

import com.mojang.blaze3d.platform.NativeImage;
import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.data.Personnage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Assemble un skin 64x64 à partir de trois skins sources :
 * la tête du premier, le torse + les bras du deuxième, les jambes du troisième.
 * Les textures assemblées sont mises en cache par combinaison.
 */
public final class SkinComposer {
    private SkinComposer() {}

    // Rectangles {x1, y1, x2, y2} de la texture Minecraft 64x64 (format classique).
    private static final int[][] TETE = {{0, 0, 64, 16}};
    private static final int[][] CORPS = {
            {16, 16, 40, 32}, {40, 16, 56, 32},   // torse + bras droit
            {16, 32, 40, 48}, {40, 32, 56, 48},   // surcouches torse + bras droit
            {32, 48, 48, 64}, {48, 48, 64, 64}};  // bras gauche + surcouche
    private static final int[][] JAMBES = {
            {0, 16, 16, 32}, {0, 32, 16, 48},     // jambe droite + surcouche
            {16, 48, 32, 64}, {0, 48, 16, 64}};   // jambe gauche + surcouche

    private static final Map<String, PlayerSkin> CACHE = new HashMap<>();
    /** Petit cache LRU des skins sources (évite de garder 2000 images en mémoire). */
    private static final Map<Integer, NativeImage> SOURCES = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, NativeImage> eldest) {
            if (size() > 48) {
                eldest.getValue().close();
                return true;
            }
            return false;
        }
    };

    /** Texture unique réutilisée pour l'aperçu de l'écran de création. */
    @Nullable private static DynamicTexture apercuTexture;
    @Nullable private static PlayerSkin apercuSkin;
    @Nullable private static String apercuCle;

    public static ResourceLocation source(int index) {
        return CitizenPersonnage.id(String.format("textures/skins/s%04d.png", index + 1));
    }

    /** Doit être appelé sur le thread de rendu. */
    @Nullable
    public static PlayerSkin skin(Personnage p) {
        String cle = p.cleSkin();
        PlayerSkin s = CACHE.get(cle);
        if (s != null) return s;
        NativeImage tete = charger(p.tete());
        NativeImage corps = charger(p.corps());
        NativeImage jambes = charger(p.jambes());
        if (tete == null || corps == null || jambes == null) return null;

        NativeImage out = new NativeImage(64, 64, true);
        copier(tete, out, TETE);
        copier(corps, out, CORPS);
        copier(jambes, out, JAMBES);

        ResourceLocation rl = CitizenPersonnage.id("compose/" + cle);
        Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(out));
        s = new PlayerSkin(rl, null, null, null, PlayerSkin.Model.WIDE, true);
        CACHE.put(cle, s);
        return s;
    }

    /** Aperçu : une seule texture mise à jour à chaque changement (pas de fuite mémoire en parcourant les 2000 skins). */
    @Nullable
    public static PlayerSkin apercu(Personnage p) {
        String cle = p.cleSkin();
        if (apercuSkin != null && cle.equals(apercuCle)) return apercuSkin;
        NativeImage tete = charger(p.tete());
        NativeImage corps = charger(p.corps());
        NativeImage jambes = charger(p.jambes());
        if (tete == null || corps == null || jambes == null) return apercuSkin;
        if (apercuTexture == null) {
            apercuTexture = new DynamicTexture(new NativeImage(64, 64, true));
            ResourceLocation rl = CitizenPersonnage.id("compose/apercu");
            Minecraft.getInstance().getTextureManager().register(rl, apercuTexture);
            apercuSkin = new PlayerSkin(rl, null, null, null, PlayerSkin.Model.WIDE, true);
        }
        NativeImage px = apercuTexture.getPixels();
        if (px == null) return null;
        px.fillRect(0, 0, 64, 64, 0);
        copier(tete, px, TETE);
        copier(corps, px, CORPS);
        copier(jambes, px, JAMBES);
        apercuTexture.upload();
        apercuCle = cle;
        return apercuSkin;
    }

    private static void copier(NativeImage src, NativeImage dst, int[][] zones) {
        for (int[] z : zones) {
            for (int y = z[1]; y < z[3]; y++) {
                for (int x = z[0]; x < z[2]; x++) {
                    dst.setPixelRGBA(x, y, src.getPixelRGBA(x, y));
                }
            }
        }
    }

    @Nullable
    private static NativeImage charger(int index) {
        NativeImage img = SOURCES.get(index);
        if (img != null) return img;
        Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(source(index));
        if (res.isEmpty()) {
            CitizenPersonnage.LOGGER.warn("Skin introuvable : {}", source(index));
            return null;
        }
        try (InputStream in = res.get().open()) {
            img = NativeImage.read(in);
            if (img.getWidth() != 64 || img.getHeight() != 64) {
                CitizenPersonnage.LOGGER.warn("Skin {} ignoré : il doit faire 64x64", source(index));
                img.close();
                return null;
            }
            SOURCES.put(index, img);
            return img;
        } catch (Exception e) {
            CitizenPersonnage.LOGGER.error("Lecture du skin {} impossible", source(index), e);
            return null;
        }
    }

    /** Libère toutes les textures (déconnexion). */
    public static void vider() {
        Minecraft mc = Minecraft.getInstance();
        for (PlayerSkin s : CACHE.values()) mc.getTextureManager().release(s.texture());
        CACHE.clear();
        if (apercuSkin != null) mc.getTextureManager().release(apercuSkin.texture());
        apercuTexture = null;
        apercuSkin = null;
        apercuCle = null;
        SOURCES.values().forEach(NativeImage::close);
        SOURCES.clear();
    }
}
