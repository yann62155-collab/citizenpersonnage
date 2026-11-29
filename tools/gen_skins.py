#!/usr/bin/env python3
"""Générateur de skins médiévaux pour Citizen Personnage.

Produit N skins Minecraft 64x64 (format classique, bras de 4 px) :
- tête toujours visible (visage, cheveux, barbe) ;
- AUCUN masque, casque ni cagoule : les calques de surcouche (chapeau, veste,
  manches, jambières) restent entièrement transparents.
Chaque skin est déterministe (graine = numéro), et les doublons sont écartés.

Usage : python3 gen_skins.py <dossier_sortie> <nombre> <fichier_java_count>
"""
import hashlib
import os
import random
import sys

from PIL import Image

# ---------------------------------------------------------------- palettes
SKIN_TONES = [
    (255, 224, 196), (247, 208, 172), (236, 188, 150), (224, 172, 132),
    (204, 150, 112), (184, 128, 92), (158, 106, 74), (130, 86, 58),
    (104, 68, 46), (82, 54, 38), (240, 200, 165), (215, 165, 125),
]
HAIR = [
    (30, 24, 20), (52, 36, 26), (78, 52, 34), (104, 70, 42), (140, 96, 56),
    (176, 128, 72), (214, 178, 112), (232, 208, 150), (150, 62, 32),
    (186, 84, 40), (120, 120, 120), (196, 196, 190), (60, 44, 38), (92, 30, 24),
]
EYES = [(60, 40, 24), (86, 56, 30), (40, 80, 140), (60, 120, 160), (60, 110, 60),
        (100, 120, 70), (90, 90, 100), (30, 30, 30)]
CLOTH = [
    (122, 28, 32), (150, 40, 36), (90, 20, 26), (40, 56, 110), (30, 40, 80),
    (60, 90, 140), (40, 90, 50), (30, 66, 40), (86, 110, 50), (120, 86, 44),
    (96, 64, 36), (70, 46, 28), (150, 120, 70), (190, 170, 120), (210, 196, 160),
    (90, 90, 90), (50, 50, 54), (28, 28, 32), (110, 60, 110), (70, 40, 80),
    (160, 100, 40), (180, 130, 50), (100, 30, 60), (60, 100, 100), (40, 70, 70),
    (140, 140, 130), (200, 200, 190), (130, 50, 20), (80, 70, 40), (160, 60, 70),
]
LEATHER = [(92, 60, 34), (110, 74, 42), (70, 46, 28), (54, 36, 24), (130, 92, 54),
           (40, 30, 24), (30, 26, 24)]
METAL = [(212, 175, 55), (190, 150, 60), (180, 180, 186), (140, 140, 150), (160, 110, 60)]


def clamp(v):
    return max(0, min(255, int(v)))


def shade(c, f):
    return tuple(clamp(x * f) for x in c[:3]) + (255,)


def jitter(rng, c, amount=6):
    return tuple(clamp(x + rng.randint(-amount, amount)) for x in c[:3]) + (255,)


def mix(a, b, t):
    return tuple(clamp(a[i] * (1 - t) + b[i] * t) for i in range(3)) + (255,)


# ------------------------------------------------------------- géométrie
# Faces d'un pavé dans la texture : (dx, dy, largeur, hauteur)
def faces(ox, oy, w, h, d):
    return {
        "top": (ox + d, oy, w, d),
        "bottom": (ox + d + w, oy, w, d),
        "right": (ox, oy + d, d, h),
        "front": (ox + d, oy + d, w, h),
        "left": (ox + d + w, oy + d, d, h),
        "back": (ox + 2 * d + w, oy + d, w, h),
    }


HEAD = faces(0, 0, 8, 8, 8)
BODY = faces(16, 16, 8, 12, 4)
R_ARM = faces(40, 16, 4, 12, 4)
L_ARM = faces(32, 48, 4, 12, 4)
R_LEG = faces(0, 16, 4, 12, 4)
L_LEG = faces(16, 48, 4, 12, 4)

SIDE_ORDER = ["front", "left", "back", "right"]  # tour complet d'un membre


class Canvas:
    def __init__(self):
        self.img = Image.new("RGBA", (64, 64), (0, 0, 0, 0))
        self.px = self.img.load()

    def put(self, x, y, c):
        self.px[x, y] = c

    def face_put(self, box, fx, fy, c):
        bx, by, w, h = box
        if 0 <= fx < w and 0 <= fy < h:
            self.px[bx + fx, by + fy] = c

    def fill_face(self, box, fn):
        bx, by, w, h = box
        for y in range(h):
            for x in range(w):
                self.px[bx + x, by + y] = fn(x, y, w, h)


def noisy(rng, base, n=5):
    return lambda x, y, w, h: jitter(rng, base, n)


# ----------------------------------------------------------------- tête
def paint_head(cv, rng, p):
    skin = p["skin"]
    hair = p["hair"]
    for name, box in HEAD.items():
        f = {"top": 1.05, "bottom": 0.8, "front": 1.0, "back": 0.9,
             "left": 0.92, "right": 0.92}[name]
        cv.fill_face(box, lambda x, y, w, h, f=f: jitter(rng, shade(skin, f), 4))

    style = p["hair_style"]
    hlen = p["hair_len"]  # 2..8 lignes à l'arrière

    def hcol(f=1.0):
        return jitter(rng, shade(hair, f), 7)

    # dessus
    if style != "chauve":
        cv.fill_face(HEAD["top"], lambda x, y, w, h: hcol(1.08))
    elif rng.random() < 0.5:
        cv.fill_face(HEAD["top"], lambda x, y, w, h: jitter(rng, shade(skin, 1.12), 5))

    if style == "chauve":
        # couronne de cheveux courts
        for side in ("left", "right", "back"):
            bx, by, w, h = HEAD[side]
            for x in range(w):
                for y in (2, 3):
                    if rng.random() < 0.85:
                        cv.face_put(HEAD[side], x, y, hcol(0.9))
    else:
        # arrière
        bx, by, w, h = HEAD["back"]
        for x in range(w):
            ln = hlen + (rng.randint(-1, 0) if style in ("boucles", "long") else 0)
            for y in range(min(8, ln)):
                cv.face_put(HEAD["back"], x, y, hcol(0.95 - 0.02 * y))
        if style == "tresse":
            for y in range(8):
                cv.face_put(HEAD["back"], 3, y, hcol(0.75 if y % 2 else 1.0))
                cv.face_put(HEAD["back"], 4, y, hcol(1.0 if y % 2 else 0.75))
        # côtés : derrière l'oreille et dessus
        for side in ("left", "right"):
            bx, by, w, h = HEAD[side]
            for x in range(w):
                # côté « arrière » de la face latérale
                back_side = (x >= 5) if side == "left" else (x <= 2)
                top_rows = 2 if style in ("court", "rase") else 3
                ln = top_rows
                if back_side:
                    ln = hlen
                if style in ("long", "boucles", "tresse", "queue"):
                    ln = max(ln, hlen if style == "long" else ln)
                    if style == "long":
                        ln = max(top_rows, hlen - (0 if back_side else 2))
                for y in range(min(8, ln)):
                    cv.face_put(HEAD[side], x, y, hcol(0.9))
        # front : frange / raie
        fr = p["fringe"]
        for x in range(8):
            rows = 1
            if fr == "frange":
                rows = 2
            elif fr == "raie":
                rows = 2 if x in (0, 1, 5, 6, 7) else 1
            elif fr == "meche":
                rows = 3 if x in (0, 1, 2) else (2 if x == 3 else 1)
            elif fr == "degage":
                rows = 1
            if style == "rase":
                rows = 1
            for y in range(rows):
                cv.face_put(HEAD["front"], x, y, hcol(1.0 if y == 0 else 0.9))
        if style in ("long", "boucles"):
            # cheveux tombant sur les côtés du visage
            for y in range(2, min(8, hlen)):
                cv.face_put(HEAD["front"], 0, y, hcol(0.85))
                cv.face_put(HEAD["front"], 7, y, hcol(0.85))
        if style == "boucles":
            for side in ("back", "left", "right"):
                bx, by, w, h = HEAD[side]
                for x in range(w):
                    for y in range(h):
                        if (x + y) % 3 == 0 and cv.px[bx + x, by + y] != (0, 0, 0, 0):
                            pass
            for _ in range(10):
                side = rng.choice(["back", "left", "right", "top"])
                bx, by, w, h = HEAD[side]
                x, y = rng.randrange(w), rng.randrange(min(h, max(1, hlen)))
                cv.face_put(HEAD[side], x, y, hcol(1.2))
        if style == "queue":
            for y in range(3, 8):
                cv.face_put(HEAD["back"], 3, y, hcol(1.0))
                cv.face_put(HEAD["back"], 4, y, hcol(0.85))
            cv.face_put(HEAD["back"], 3, 3, jitter(rng, p["accent"], 4))
            cv.face_put(HEAD["back"], 4, 3, jitter(rng, p["accent"], 4))

    # visage
    F = HEAD["front"]
    eye = p["eyes"]
    ey = 4
    brow = shade(hair, 0.8) if style != "chauve" else shade(hair, 0.9)
    white = (236, 236, 236, 255)
    if p["eye_style"] == 0:
        for x0 in (1, 5):
            cv.face_put(F, x0, ey, white)
            cv.face_put(F, x0 + 1, ey, jitter(rng, eye, 4))
    elif p["eye_style"] == 1:
        for x0 in (1, 5):
            cv.face_put(F, x0, ey, jitter(rng, eye, 4))
            cv.face_put(F, x0 + 1, ey, white)
    else:
        cv.face_put(F, 1, ey, white)
        cv.face_put(F, 2, ey, jitter(rng, eye, 4))
        cv.face_put(F, 5, ey, jitter(rng, eye, 4))
        cv.face_put(F, 6, ey, white)
    if p["brows"]:
        for x in (1, 2, 5, 6):
            cv.face_put(F, x, ey - 1, jitter(rng, brow, 4))
    # nez et joues
    cv.face_put(F, 3, 5, shade(skin, 0.86))
    cv.face_put(F, 4, 5, shade(skin, 0.86))
    if p["blush"]:
        cv.face_put(F, 1, 5, mix(skin, (220, 110, 100), 0.25))
        cv.face_put(F, 6, 5, mix(skin, (220, 110, 100), 0.25))
    # bouche
    mouth = mix(skin, (140, 60, 60), 0.5)
    for x in range(3 - p["mouth_w"], 5 + p["mouth_w"]):
        cv.face_put(F, x, 6, mouth)

    # barbe
    beard = p["beard"]
    if beard != "aucune":
        bc = shade(hair, 0.95)
        if beard == "moustache":
            for x in (2, 3, 4, 5):
                cv.face_put(F, x, 5 if x in (3, 4) else 6, jitter(rng, bc, 5))
            cv.face_put(F, 3, 5, jitter(rng, bc, 5))
            cv.face_put(F, 4, 5, jitter(rng, bc, 5))
        elif beard == "bouc":
            for x in (3, 4):
                cv.face_put(F, x, 7, jitter(rng, bc, 5))
            for x in (3, 4):
                cv.face_put(F, x, 5, jitter(rng, bc, 5))
        else:  # pleine / courte
            rows = (6, 7) if beard == "courte" else (5, 6, 7)
            for y in rows:
                for x in range(8):
                    if y == 6 and 3 <= x <= 4 and beard == "pleine":
                        continue
                    if y == 6 and 2 <= x <= 5 and beard == "courte":
                        continue
                    if y == 5 and 3 <= x <= 4:
                        cv.face_put(F, x, y, jitter(rng, bc, 5))
                        continue
                    if y == 5 and beard == "pleine" and x in (0, 7):
                        cv.face_put(F, x, y, jitter(rng, bc, 5))
                        continue
                    if y >= 6 or beard == "courte":
                        cv.face_put(F, x, y, jitter(rng, shade(bc, 1.0 - 0.04 * (y - 5)), 5))
            for side in ("left", "right"):
                for x in range(8):
                    for y in (rows[0], 6, 7):
                        near_front = (x <= 3) if side == "left" else (x >= 4)
                        if near_front:
                            cv.face_put(HEAD[side], x, y, jitter(rng, shade(bc, 0.9), 5))
            cv.fill_face(HEAD["bottom"], lambda x, y, w, h: jitter(rng, shade(bc, 0.8), 5)
                         if y >= 3 else jitter(rng, shade(skin, 0.8), 4))
    # cou (dessous de tête)
    if beard == "aucune":
        cv.fill_face(HEAD["bottom"], lambda x, y, w, h: jitter(rng, shade(skin, 0.8), 4))


# ----------------------------------------------------------------- corps
def body_column_color(rng, p, face, x, y, w):
    """Couleur d'un pixel du torse (y = 0..11 de haut en bas)."""
    main = p["tunic"]
    sec = p["undershirt"]
    style = p["body_style"]
    belt_y = p["belt_y"]
    c = main
    f = {"front": 1.0, "back": 0.9, "left": 0.92, "right": 0.92}[face]

    if style == "gilet" and face == "front":
        # gilet ouvert sur chemise
        if 3 <= x <= 4:
            c = sec
    if style == "robe":
        pass
    if style == "tablier" and face == "front" and y >= 3:
        if 1 <= x <= 6:
            c = p["apron"]
    if style == "gambison":
        if y % 3 == 2:
            f *= 0.86
    if style == "pourpoint" and face == "front":
        if x in (3, 4) and y < belt_y and y % 2 == 0:
            return jitter(rng, p["metal"], 4)
    if style == "jaque" and face == "front":
        if x in (0, 7):
            c = p["trim"]
    if style == "ecossais":
        if (x + y) % 4 == 0 or (x - y) % 4 == 0:
            c = mix(main, p["trim"], 0.5)
    if style == "manteau":
        if face == "front" and x in (3, 4):
            c = p["trim"]

    # col
    if y == 0:
        if p["collar"] == "rond" and face == "front" and 2 <= x <= 5:
            return jitter(rng, shade(p["skin"], 0.95), 3)
        if p["collar"] == "v" and face == "front" and (x in (3, 4) or (y == 0 and x in (2, 5))):
            return jitter(rng, shade(p["skin"], 0.95), 3)
        if p["collar"] == "bordure":
            c = p["trim"]
    if y == 1 and p["collar"] == "v" and face == "front" and x in (3, 4):
        return jitter(rng, shade(p["skin"], 0.9), 3)

    # ceinture
    if p["belt"] and y in (belt_y, belt_y + 1) and belt_y + 1 < 12:
        if face == "front" and x in (3, 4) and y == belt_y:
            return jitter(rng, p["metal"], 4)
        return jitter(rng, shade(p["belt_col"], f if y == belt_y else f * 0.85), 4)
    # bas de tunique (ourlet)
    if y == 11 and p["hem"]:
        c = p["trim"]
    if p["sash"] and face in ("front", "back"):
        # écharpe en diagonale
        if (x + y) == 8 or (x + y) == 9:
            c = p["sash_col"]
    return jitter(rng, shade(c, f), 6)


def paint_body(cv, rng, p):
    for face in ("front", "back", "left", "right"):
        bx, by, w, h = BODY[face]
        for y in range(h):
            for x in range(w):
                cv.put(bx + x, by + y, body_column_color(rng, p, face, x, y, w))
    cv.fill_face(BODY["top"], lambda x, y, w, h: jitter(rng, shade(p["tunic"], 1.05), 5))
    cv.fill_face(BODY["bottom"], lambda x, y, w, h: jitter(rng, shade(p["tunic"], 0.75), 5))
    # emblème brodé
    if p["emblem"]:
        e = p["metal"]
        for (x, y) in ((3, 4), (4, 4), (3, 5), (4, 5), (2, 4), (5, 4)):
            if p["emblem"] == 1 or (x, y) in ((3, 4), (4, 4), (3, 5), (4, 5)):
                cv.face_put(BODY["front"], x, y, jitter(rng, e, 4))


def paint_arm(cv, rng, p, box, mirror):
    main = p["sleeve"]
    sl = p["sleeve_len"]  # 12 = longue, 6 = courte, 0 = sans manche
    skin = p["skin"]
    for i, face in enumerate(SIDE_ORDER):
        bx, by, w, h = box[face]
        f = {"front": 1.0, "back": 0.88, "left": 0.92, "right": 0.95}[face]
        for y in range(h):
            for x in range(w):
                if y < sl:
                    c = main
                    if p["cuff"] and y == sl - 1 and sl < 12:
                        c = p["trim"]
                    if p["cuff"] and sl == 12 and y == 9:
                        c = p["trim"]
                    if p["shoulder"] and y < 2:
                        c = p["shoulder_col"]
                    col = jitter(rng, shade(c, f), 6)
                else:
                    col = jitter(rng, shade(skin, f * 0.97), 4)
                if p["gloves"] and y >= 10:
                    col = jitter(rng, shade(p["glove_col"], f), 5)
                elif p["bracers"] and 7 <= y <= 9:
                    col = jitter(rng, shade(p["bracer_col"], f), 5)
                cv.put(bx + x, by + y, col)
    top = p["shoulder_col"] if p["shoulder"] else (main if sl > 0 else skin)
    cv.fill_face(box["top"], lambda x, y, w, h: jitter(rng, shade(top, 1.05), 5))
    hand = p["glove_col"] if p["gloves"] else skin
    cv.fill_face(box["bottom"], lambda x, y, w, h: jitter(rng, shade(hand, 0.85), 4))


# ---------------------------------------------------------------- jambes
def paint_leg(cv, rng, p, box, left):
    pants = p["pants"]
    boot_h = p["boot_h"]  # nombre de lignes de bottes (0..8)
    boot = p["boot"]
    style = p["leg_style"]
    for face in SIDE_ORDER:
        bx, by, w, h = box[face]
        f = {"front": 1.0, "back": 0.88, "left": 0.92, "right": 0.95}[face]
        for y in range(h):
            for x in range(w):
                c = pants
                if style == "jupe" and y < 6:
                    c = p["tunic_bottom"]
                if style == "rayures" and x % 2 == 0:
                    c = mix(pants, p["trim"], 0.35)
                if style == "bandes" and y >= 12 - boot_h - 4 and (y % 2 == 0):
                    c = p["wrap"]
                if style == "genouilleres" and y in (5, 6) and face == "front":
                    c = p["metal"]
                if style == "deuxtons":
                    c = pants if left else p["pants2"]
                if y >= 12 - boot_h:
                    c = boot
                    if y == 12 - boot_h and p["boot_cuff"]:
                        c = shade(boot, 1.25)
                    if y == 11:
                        c = shade(boot, 0.7)
                cv.put(bx + x, by + y, jitter(rng, shade(c, f), 5))
    cv.fill_face(box["top"], lambda x, y, w, h: jitter(rng, shade(pants, 1.0), 5))
    cv.fill_face(box["bottom"], lambda x, y, w, h: jitter(rng, shade(boot, 0.55), 4))


# -------------------------------------------------------------- tirage
def params(rng):
    tunic = rng.choice(CLOTH)
    p = {
        "skin": rng.choice(SKIN_TONES),
        "hair": rng.choice(HAIR),
        "hair_style": rng.choices(
            ["court", "long", "chauve", "boucles", "tresse", "queue", "rase"],
            [30, 22, 6, 12, 8, 10, 12])[0],
        "hair_len": rng.randint(2, 8),
        "fringe": rng.choice(["simple", "frange", "raie", "meche", "degage"]),
        "eyes": rng.choice(EYES),
        "eye_style": rng.randint(0, 2),
        "brows": rng.random() < 0.85,
        "blush": rng.random() < 0.25,
        "mouth_w": rng.randint(0, 1),
        "beard": rng.choices(["aucune", "moustache", "bouc", "courte", "pleine"],
                             [45, 10, 10, 18, 17])[0],
        "accent": rng.choice(CLOTH),
        "tunic": tunic,
        "undershirt": rng.choice(CLOTH[12:16] + [(220, 210, 190)]),
        "trim": rng.choice(CLOTH + METAL[:2]),
        "apron": rng.choice([(200, 190, 160), (150, 120, 80), (110, 80, 50), (220, 220, 210)]),
        "body_style": rng.choice(["tunique", "gilet", "robe", "tablier", "gambison",
                                  "pourpoint", "jaque", "ecossais", "manteau"]),
        "collar": rng.choice(["aucun", "rond", "v", "bordure"]),
        "belt": rng.random() < 0.8,
        "belt_y": rng.randint(7, 9),
        "belt_col": rng.choice(LEATHER),
        "metal": rng.choice(METAL),
        "hem": rng.random() < 0.4,
        "sash": rng.random() < 0.12,
        "sash_col": rng.choice(CLOTH),
        "emblem": rng.choices([0, 1, 2], [80, 10, 10])[0],
        "sleeve": tunic if rng.random() < 0.7 else rng.choice(CLOTH),
        "sleeve_len": rng.choices([12, 8, 5, 0], [55, 20, 17, 8])[0],
        "cuff": rng.random() < 0.4,
        "shoulder": rng.random() < 0.15,
        "shoulder_col": rng.choice(LEATHER + METAL[2:4]),
        "gloves": rng.random() < 0.25,
        "glove_col": rng.choice(LEATHER),
        "bracers": rng.random() < 0.15,
        "bracer_col": rng.choice(LEATHER),
        "pants": rng.choice(CLOTH[9:18] + CLOTH[3:7] + LEATHER[:3]),
        "pants2": rng.choice(CLOTH),
        "tunic_bottom": tunic,
        "leg_style": rng.choices(["simple", "jupe", "rayures", "bandes", "genouilleres", "deuxtons"],
                                 [45, 15, 8, 14, 8, 10])[0],
        "wrap": rng.choice([(200, 190, 160), (150, 130, 100), (120, 110, 90)]),
        "boot": rng.choice(LEATHER),
        "boot_h": rng.choices([2, 3, 4, 5, 6], [10, 25, 30, 20, 15])[0],
        "boot_cuff": rng.random() < 0.4,
    }
    return p


def make_skin(seed):
    rng = random.Random(seed * 7919 + 17)
    p = params(rng)
    cv = Canvas()
    paint_head(cv, rng, p)
    paint_body(cv, rng, p)
    paint_arm(cv, rng, p, R_ARM, False)
    paint_arm(cv, rng, p, L_ARM, True)
    paint_leg(cv, rng, p, R_LEG, False)
    paint_leg(cv, rng, p, L_LEG, True)
    return cv.img


def signature(img):
    # signature sans bruit : on réduit la précision pour repérer les quasi-doublons
    data = bytes(v // 24 for px in img.getdata() for v in px)
    return hashlib.sha1(data).hexdigest()


def preview(img, scale=4):
    """Vue de face à plat (tête, torse, bras, jambes)."""
    out = Image.new("RGBA", (16, 32), (0, 0, 0, 0))
    def cp(box, dx, dy):
        bx, by, w, h = box
        out.paste(img.crop((bx, by, bx + w, by + h)), (dx, dy))
    cp(HEAD["front"], 4, 0)
    cp(BODY["front"], 4, 8)
    cp(R_ARM["front"], 0, 8)
    cp(L_ARM["front"], 12, 8)
    cp(R_LEG["front"], 4, 20)
    cp(L_LEG["front"], 8, 20)
    return out.resize((16 * scale, 32 * scale), Image.NEAREST)


def main():
    outdir, count, java_out = sys.argv[1], int(sys.argv[2]), sys.argv[3]
    os.makedirs(outdir, exist_ok=True)
    seen = set()
    seed = 0
    made = 0
    sheet_imgs = []
    while made < count:
        img = make_skin(seed)
        seed += 1
        sig = signature(img)
        if sig in seen:
            continue
        seen.add(sig)
        # contrôle : aucune surcouche ne doit être opaque (pas de masque)
        assert img.getpixel((40, 8))[3] == 0 and img.getpixel((20, 36))[3] == 0
        made += 1
        img.save(os.path.join(outdir, "s%04d.png" % made), optimize=True)
        if made <= 120:
            sheet_imgs.append(preview(img))
    # planche d'aperçu
    cols = 20
    rows = (len(sheet_imgs) + cols - 1) // cols
    sheet = Image.new("RGBA", (cols * 72, rows * 136), (34, 26, 20, 255))
    for i, im in enumerate(sheet_imgs):
        sheet.paste(im, ((i % cols) * 72 + 4, (i // cols) * 136 + 4), im)
    sheet.save(os.path.join(os.path.dirname(java_out) if False else ".", "apercu_skins.png"))
    with open(java_out, "w", encoding="utf-8") as f:
        f.write("package fr.citizen.personnage;\n\n"
                "/** Généré par tools/gen_skins.py : ne pas modifier à la main. */\n"
                "public final class SkinCatalog {\n"
                "    public static final int COUNT = %d;\n\n"
                "    private SkinCatalog() {}\n}\n" % made)
    print("skins générés :", made, "(graines essayées :", seed, ")")


if __name__ == "__main__":
    main()
