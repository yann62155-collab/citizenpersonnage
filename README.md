# Citizen Personnage (`citizenpersonnage`)

Mod NeoForge **21.1.215** (Minecraft 1.21.1, Java 21) pour le serveur RP Citizen.
À installer **sur le serveur ET chez les joueurs** (via Citizen Updater).

## Ce que fait le mod
1. À sa première connexion, le joueur ne peut pas jouer : il est bloqué sur place, invulnérable,
   et un écran opaque (le monde est caché) lui demande de créer son personnage.
2. Il choisit sa **tête**, son **corps** (torse + bras) et ses **jambes** séparément parmi
   **2000 skins médiévaux** inclus dans le mod (tous avec un visage visible, **aucun masque,
   casque ni cagoule**), avec un aperçu 3D, des flèches ±1 / ±10, un numéro à taper et des boutons « Hasard ».
   → 2000 × 2000 × 2000 combinaisons possibles.
3. Ou il coche **« Mon propre skin »** : il garde le skin de son compte Minecraft.
4. Il entre son **prénom** et son **nom** (lettres, accents, tiret, apostrophe ; 2 à 20 caractères,
   mêmes règles que le recensement de Citizen Economy). Noms uniques (réglable).
5. Une fois validé : son nom RP s'affiche au-dessus de sa tête et dans le chat, il est
   téléporté au **bureau du recensement** (si un admin l'a défini) et reçoit le message
   l'invitant à se faire recenser.

**Joueurs console (Bedrock, avec Citizen Bedrock sur le serveur)** : la création se fait dans un menu
natif Bedrock (prénom, nom, apparence : mon propre skin / au hasard / numéros), et `/personnage` ouvre
la liste de leurs personnages s'ils ont le droit d'en avoir plusieurs. Les joueurs PC voient le skin choisi ;
sur console, Geyser affiche le skin d'origine de chacun.

Tout le monde voit le skin assemblé des autres joueurs (y compris la tête dans la liste Tab).

## Commandes
Joueurs :
- `/personnage` — rouvre la création (ou affiche ton personnage).
- `/personnage creer <tête> <corps> <jambes> <Prénom> <Nom>` — pour les joueurs sans le mod (console / Bedrock).
- `/personnage aleatoire <Prénom> <Nom>` — skin tiré au hasard.
- `/personnage monskin <Prénom> <Nom>` — garder son propre skin.

Plusieurs personnages (staff OP et joueurs autorisés) :
- `/personnage` — ouvre l'écran « Tes personnages » (jouer, nouveau, supprimer).
- `/personnage liste` · `/personnage changer <n>` · `/personnage nouveau` · `/personnage supprimer <n>` · `/personnage annuler`
- À la connexion, un joueur qui a plusieurs personnages choisit avec lequel il entre dans le royaume.
- Le personnage joué est celui que tout le monde voit (skin + nom).
- **Chaque personnage a ses propres données** dans les autres mods Citizen :
  - Citizen Economy 0.1.2+ : compte en banque, entreprises (patron, gérant, employé), demandes,
    **recensement** (donc la ligne de la liste Tab de Citizen Tab), employé de la couronne, factures, notifications ;
  - Citizen Factions 1.5.0+ : faction, grade, demandes d'adhésion, liens avec les dragons ;
  - Citizen Tailleur : tenue portée ;
  - Citizen Métiers : les droits de métier suivent l'entreprise du personnage joué.
  Le personnage joué utilise l'UUID du compte ; les autres sont rangés sous leur propre identifiant.
  Un nouveau personnage repart de zéro et doit se faire recenser.
- Restent communs au compte : inventaire (et donc les pièces dans l'inventaire), position, XP, OP/admin.
- On ne peut pas supprimer le personnage qu'on joue (en jouer un autre d'abord).

Admins (OP niveau 2) :
- `/cperso autoriser <joueur> [max]` — autorise un joueur à avoir plusieurs personnages (3 par défaut).
- `/cperso interdire <joueur>` · `/cperso autorises`
- `/cperso recensement definir` — le bureau du recensement = ta position actuelle.
- `/cperso recensement retirer`
- `/cperso reset <joueurs>` — supprime tous ses personnages et renvoie le joueur à la création.
- `/cperso info <joueur>` — prénom, nom et numéros de skin.
- `/cperso stats`

## Configuration
`world/serverconfig/citizenpersonnage-server.toml` :
- `nomAuDessusDeLaTete` (true) — nom RP au-dessus de la tête et dans le chat.
  Un surnom donné avec Citizen Noms reste prioritaire.
- `nomDansTab` (false) — laissé à Citizen Tab par défaut.
- `nomsUniques` (true)
- `maxPersonnagesStaff` (5) — personnages max pour le staff OP (1 = pas de multi-personnages pour le staff).
- `maxPersonnagesAutorises` (3) — valeur par défaut de `/cperso autoriser`.
- `messageRecensement`

## Pour les autres mods Citizen
- `fr.citizen.personnage.api.PersonnageAPI.nom(server, uuid)` → `{prénom, nom}`.
- Sans dépendance : données persistantes du joueur, clé `CitizenPersonnage`
  (personnage joué : `prenom`, `nom`, `tete`, `corps`, `jambes`, `nombre` ; -1 = son propre skin).
- `PersonnageAPI.tous(server, uuid)` → tous les personnages du joueur.
- Sauvegarde : `world/data/citizenpersonnage.dat`.

## Skins
Générés par `tools/gen_skins.py` (Python + Pillow) dans
`src/main/resources/assets/citizenpersonnage/textures/skins/s0001.png … s2000.png`.
Pour en générer plus : `python3 tools/gen_skins.py src/main/resources/assets/citizenpersonnage/textures/skins 3000 src/main/java/fr/citizen/personnage/SkinCatalog.java`.
On peut aussi remplacer ou ajouter des PNG 64×64 (format classique) à la main en gardant la numérotation
et en mettant à jour `SkinCatalog.COUNT`. Aperçu : `docs/apercu_skins.png`.

## Compilation
GitHub Actions (`.github/workflows/build.yml`) : le .jar est publié en Release à chaque push sur `main`.
