package fr.citizen.personnage.client;

import com.mojang.blaze3d.platform.NativeImage;
import fr.citizen.personnage.CitizenPersonnage;
import fr.citizen.personnage.data.Personnage;
import fr.citizen.personnage.data.Resolution;
import fr.citizen.personnage.data.SkinData;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Assemble un skin à partir de trois skins sources :
 * la tête du premier, le torse + les bras du deuxième, les jambes du troisième.
 * Les skins peuvent faire de 64x64 à 1024x1024 (HD) : le skin assemblé prend la plus grande taille
 * des trois, les parties plus petites sont agrandies sans flou.
 * Les textures assemblées sont mises en cache par combinaison.
 */
public final class SkinComposer {
    private SkinComposer() {}

    // Rectangles {x1, y1, x2, y2} de la texture Minecraft, exprimés pour un skin 64x64 (format classique).
    private static final int[][] TETE = {{0, 0, 64, 16}};
    private static final int[][] CORPS = {
            {16, 16, 40, 32}, {40, 16, 56, 32},   // torse + bras droit
            {16, 32, 40, 48}, {40, 32, 56, 48},   // surcouches torse + bras droit
            {32, 48, 48, 64}, {48, 48, 64, 64}};  // bras gauche + surcouche
    private static final int[][] JAMBES = {
            {0, 16, 16, 32}, {0, 32, 16, 48},     // jambe droite + surcouche
            {16, 48, 32, 64}, {0, 48, 16, 64}};   // jambe gauche + surcouche

    private static final Map<String, PlayerSkin> CACHE = new HashMap<>();

    /** Skins sources gardés en mémoire : au plus ~16 millions de pixels (64 Mo), soit 4096 skins 64x64 ou 16 skins 1024x1024. */
    private static final long PIXELS_MAX = 16L * 1024 * 1024;
    private static final LinkedHashMap<Integer, NativeImage> SOURCES = new LinkedHashMap<>(64, 0.75f, true);
    private static long pixelsSources;

    /** Texture unique réutilisée pour l'aperçu de l'écran de création. */
    @Nullable private static DynamicTexture apercuTexture;
    @Nullable private static PlayerSkin apercuSkin;
    @Nullable private static String apercuCle;

    /** Skins personnalisés des joueurs : joueur → (contenu, texture). */
    private record Perso(String cle, PlayerSkin skin) {}
    private static final Map<UUID, Perso> PERSOS = new HashMap<>();
    @Nullable private static Perso apercuPerso;

    /** Texture du skin personnalisé d'un joueur (refaite seulement si son skin a changé). */
    @Nullable
    public static PlayerSkin perso(UUID joueur, SkinData data) {
        if (data == null || data.vide()) return null;
        Perso p = PERSOS.get(joueur);
        if (p != null && p.cle().equals(data.cle())) return p.skin();
        PlayerSkin s = creerPerso(CitizenPersonnage.id("perso/" + joueur), data);
        if (s == null) return null;
        PERSOS.put(joueur, new Perso(data.cle(), s));
        return s;
    }

    /** Aperçu d'un skin personnalisé (écrans de création, de choix et de modification). */
    @Nullable
    public static PlayerSkin apercuPerso(SkinData data) {
        if (data == null || data.vide()) return null;
        if (apercuPerso != null && apercuPerso.cle().equals(data.cle())) return apercuPerso.skin();
        PlayerSkin s = creerPerso(CitizenPersonnage.id("perso/apercu"), data);
        if (s == null) return null;
        apercuPerso = new Perso(data.cle(), s);
        return s;
    }

    @Nullable
    private static PlayerSkin creerPerso(ResourceLocation rl, SkinData data) {
        try {
            NativeImage img = NativeImage.read(new java.io.ByteArrayInputStream(data.png()));
            if (!Resolution.valide(img.getWidth(), img.getHeight())) {
                img.close();
                return null;
            }
            // register() remplace (et libère) l'ancienne texture du même nom.
            Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(img));
            return new PlayerSkin(rl, null, null, null, data.fin() ? PlayerSkin.Model.SLIM : PlayerSkin.Model.WIDE, true);
        } catch (Exception e) {
            CitizenPersonnage.LOGGER.warn("Skin personnalisé illisible", e);
            return null;
        }
    }

    public static void oublierPerso(UUID joueur) {
        Perso p = PERSOS.remove(joueur);
        if (p != null) Minecraft.getInstance().getTextureManager().release(p.skin().texture());
    }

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

        int taille = taille(tete, corps, jambes);
        NativeImage out = new NativeImage(taille, taille, true);
        assembler(tete, corps, jambes, out);
        elaguer();

        ResourceLocation rl = CitizenPersonnage.id("compose/" + cle);
        Minecraft.getInstance().getTextureManager().register(rl, new DynamicTexture(out));
        s = new PlayerSkin(rl, null, null, null, PlayerSkin.Model.WIDE, true);
        CACHE.put(cle, s);
        return s;
    }

    /** Aperçu : une seule texture mise à jour à chaque changement (pas de fuite mémoire en parcourant le catalogue). */
    @Nullable
    public static PlayerSkin apercu(Personnage p) {
        String cle = p.cleSkin();
        if (apercuSkin != null && cle.equals(apercuCle)) return apercuSkin;
        NativeImage tete = charger(p.tete());
        NativeImage corps = charger(p.corps());
        NativeImage jambes = charger(p.jambes());
        if (tete == null || corps == null || jambes == null) return apercuSkin;
        int taille = taille(tete, corps, jambes);
        ResourceLocation rl = CitizenPersonnage.id("compose/apercu");
        if (apercuTexture == null || apercuTexture.getPixels() == null || apercuTexture.getPixels().getWidth() != taille) {
            // Nouvelle taille : register() remplace et libère l'ancienne texture.
            apercuTexture = new DynamicTexture(new NativeImage(taille, taille, true));
            Minecraft.getInstance().getTextureManager().register(rl, apercuTexture);
            apercuSkin = new PlayerSkin(rl, null, null, null, PlayerSkin.Model.WIDE, true);
        }
        NativeImage px = apercuTexture.getPixels();
        if (px == null) return null;
        px.fillRect(0, 0, taille, taille, 0);
        assembler(tete, corps, jambes, px);
        elaguer();
        apercuTexture.upload();
        apercuCle = cle;
        return apercuSkin;
    }

    private static int taille(NativeImage a, NativeImage b, NativeImage c) {
        return Math.max(a.getWidth(), Math.max(b.getWidth(), c.getWidth()));
    }

    private static void assembler(NativeImage tete, NativeImage corps, NativeImage jambes, NativeImage out) {
        copier(tete, out, TETE);
        copier(corps, out, CORPS);
        copier(jambes, out, JAMBES);
    }

    /** Copie les zones (données en coordonnées 64x64) en tenant compte de la taille de chaque image. */
    private static void copier(NativeImage src, NativeImage dst, int[][] zones) {
        int ts = src.getWidth(), td = dst.getWidth();
        int f = td / 64;
        for (int[] z : zones) {
            for (int y = z[1] * f; y < z[3] * f; y++) {
                int sy = y * ts / td;
                for (int x = z[0] * f; x < z[2] * f; x++) {
                    dst.setPixelRGBA(x, y, src.getPixelRGBA(x * ts / td, sy));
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
            if (!Resolution.valide(img.getWidth(), img.getHeight())) {
                CitizenPersonnage.LOGGER.warn("Skin {} ignoré : il doit être carré, de 64x64 à 1024x1024 ({}x{})",
                        source(index), img.getWidth(), img.getHeight());
                img.close();
                return null;
            }
            garder(index, img);
            return img;
        } catch (Exception e) {
            CitizenPersonnage.LOGGER.error("Lecture du skin {} impossible", source(index), e);
            return null;
        }
    }

    private static void garder(int index, NativeImage img) {
        SOURCES.put(index, img);
        pixelsSources += (long) img.getWidth() * img.getHeight();
    }

    /**
     * Libère les skins sources les plus anciens au-delà de la limite de mémoire.
     * Appelé seulement après un assemblage, pour ne jamais libérer une image en cours d'utilisation.
     */
    private static void elaguer() {
        Iterator<Map.Entry<Integer, NativeImage>> it = SOURCES.entrySet().iterator();
        // On garde toujours les 3 dernières utilisées (tête, corps, jambes).
        while (pixelsSources > PIXELS_MAX && SOURCES.size() > 3 && it.hasNext()) {
            NativeImage img = it.next().getValue();
            pixelsSources -= (long) img.getWidth() * img.getHeight();
            img.close();
            it.remove();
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
        for (Perso p : PERSOS.values()) mc.getTextureManager().release(p.skin().texture());
        PERSOS.clear();
        if (apercuPerso != null) mc.getTextureManager().release(apercuPerso.skin().texture());
        apercuPerso = null;
        SOURCES.values().forEach(NativeImage::close);
        SOURCES.clear();
        pixelsSources = 0;
    }
}
