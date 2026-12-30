# Lampe de chevet : montage

## 1. Tes composants

- **Carte** : ESP32-C3 Super Mini.
- **Ruban** : 5V, 3 contacts, RGB (type WS2812). Pas de transistor ni de résistance à ajouter.
- **Petite prise USB à 2 fils** : pas utile, la carte a déjà sa prise USB-C.

Le plan de l'intérieur et la simulation sont dans `simulation.html`.

## 2. Programme et câblage

Installe le programme avant de souder : branche la carte au PC avec un câble USB qui transfère les données, puis dis-le-moi. Si le PC ne la voit pas, garde BOOT appuyé, appuie une fois sur RST, puis lâche BOOT.

Débranche ensuite l'USB et soude :

| Ton fil | Ruban | Carte |
|---|---|---|
| blanc | +5V | 5V |
| rouge | GND | G |
| vert | DIN | 4 |

Attention, sur ta photo le rouge arrive sur GND et le blanc sur +5V. Suis chaque fil jusqu'au texte écrit sur le ruban : c'est le texte qui compte, pas la couleur.

Avant de rebrancher, vérifie qu'aucune goutte de soudure ne relie deux contacts. Teste les couleurs avant de coller.

## 3. Impression sur l'A1 mini

Les fichiers sont dans `boitier`. Pose-les tels quels, sans support, en couches de 0,2 mm.

| Pièce | Couleur | Remarque |
|---|---|---|
| `diffuseur.stl` | blanc | 0,6 mm d'épaisseur là où passe la lumière, remplissage 100 % |
| `coque.stl` | au choix | |
| `couvercle.stl` | au choix | |
| `socle.stl` | au choix | |
| `cache.stl` | au choix, en TPU | bouche le jour autour de la prise USB |

Commence par le diffuseur et la coque : tu pourras vérifier la lumière avant d'imprimer le reste.

## 4. Montage

1. Colle du papier blanc à l'intérieur de la coque si elle est de couleur foncée.
2. Colle le ruban sur le plancher de la coque, LED vers le haut. Passe les fils dans la fente.
3. Pose la coque dans le creux du couvercle, fils dans le trou.
4. Mets un bout de double-face sur le support du socle. Pose la carte dessus, prise USB dans le trou arrière, 5V du côté des fils. La paroi et la butée la bloquent quand tu branches et débranches.
5. Pose le couvercle, puis le diffuseur, tenu par deux petits points de colle.

6. Enfile le cache en TPU sur la fiche USB-C, puis pousse-le dans le trou du socle.

Alimente la lampe avec un chargeur USB de 1 A ou plus.

## 5. Première utilisation

1. Copie `Lampe.apk` sur ton téléphone et ouvre-le. Android demande d'autoriser l'installation.
2. Ouvre l'appli près de la lampe, touche « Connecter » et accepte l'association.
3. Onglet Notifs, touche « Autoriser » et active Lampe. Si Android refuse : Paramètres, Applis, Lampe, menu en haut à droite, « Autoriser les paramètres restreints ».
4. Onglet Réglages, entre ton Wi-Fi en 2,4 GHz. Sans lui, après une coupure de courant, la lampe attend ton téléphone pour retrouver l'heure.
5. Si les notifications s'arrêtent après quelques heures, mets la batterie de l'appli sur « Sans restriction ».

Chaque lampe garde son premier téléphone et refuse tous les autres. Son nom se change dans Réglages, « Nom ».

Pour changer de téléphone, branche et débranche la lampe 5 fois de suite, sans la laisser allumée plus de 10 s. Au 5e branchement elle clignote en bleu : laisse-la branchée et connecte le nouveau téléphone. Les réglages de la lampe restent.

Garde l'alarme de ton téléphone en secours : la lampe ne fait pas de son.

## 6. Claquement de doigts

1. Onglet Lampe, active « Claquement de doigts » et autorise le micro.
2. Claque des doigts : la lampe s'allume. Reclaque : elle s'éteint. Pendant un réveil, un claquement l'arrête.
3. Règle sur « Forte » si elle ne réagit pas, sur « Faible » si elle réagit toute seule. Une porte qui claque peut la déclencher.

Le téléphone écoute même écran éteint, avec une notification permanente, et ça use un peu la batterie. Le son est analysé sur le téléphone, rien n'est enregistré ni envoyé. Après un redémarrage du téléphone, rouvre l'appli une fois.

## 7. Lumières séparées

Onglet Lampe, ouvre « Avancé ». Les trois jauges montrent les trois LED en direct. Glisse sur une jauge pour son intensité, touche-la pour sa couleur. « Réunir les 3 lumières » revient à une seule couleur.

La respiration et la bougie gardent tes couleurs. L'arc-en-ciel et l'océan ont les leurs, seule l'intensité de chaque LED compte. Si la lumière 1 est à droite sur ta lampe, le ruban est collé dans l'autre sens.

## 8. Réaction au son

Quand le téléphone joue de la musique ou une vidéo, la lampe allumée suit le son. En pause, elle revient à sa lumière normale. Éteinte, elle reste éteinte.

Dans l'onglet Lampe, « Réaction au son » : l'interrupteur coupe la fonction, le curseur règle la force, et les 3 LED bougent ensemble ou séparément (gauche les graves, haut les voix, droite les aigus).

L'appli lit le son directement dans le téléphone, donc aussi au casque. Android exige l'autorisation du micro pour cela. Si le téléphone bloque cette lecture, l'appli écoute le haut-parleur avec le micro. Rien n'est enregistré ni envoyé.

La lampe doit avoir la version 1.6 ou plus.

La lampe peut aussi s'éteindre seule tous les jours : onglet Réveils, « Extinction automatique ». La lumière baisse pendant les 10 dernières minutes et s'éteint à l'heure choisie. Rallumée après, elle reste allumée jusqu'au lendemain. Il faut la version 1.8 dans la lampe.

## 9. Mises à jour

- **Appli** : elle cherche une nouvelle version à l'ouverture. Un bouton apparaît en haut, touche-le.
  - Si seul l'écran change (versions du type 1.6.1), il se remplace sur place, l'appli reste ouverte.
  - Sinon (1.7, 1.8...), Android ferme l'appli quelques secondes, puis une notification permet de la rouvrir. À partir d'Android 12, il n'y a normalement pas de fenêtre d'installation. La toute première fois, Android demande d'autoriser Lampe à installer des applis.
  - Après cette deuxième sorte de mise à jour, ou un redémarrage du téléphone, ouvre l'appli une fois pour relancer le claquement et la réaction au son.
- **Lampe** : elle vérifie une fois par jour et s'installe seule quand elle est éteinte. Il lui faut le Wi-Fi. Si la nouvelle version ne démarre pas, elle reprend l'ancienne.

Pour publier un changement d'écran seul (`index.html`) : passe `versionName` à 1.6.1, sans toucher aux autres numéros, enregistre dans git, puis lance `bash publier.sh`.

Pour publier une version complète : augmente `VERSION` dans `lampe_carte.ino`, `versionCode` et `versionName` dans `appli/app/build.gradle`, enregistre dans git, puis lance `bash publier.sh`.

L'appli est signée avec la clé `.android/debug.keystore` de ton dossier utilisateur. Garde une copie de ce fichier en lieu sûr : sans lui, il faudrait désinstaller l'appli pour la mettre à jour. Ne le mets jamais sur GitHub.

## 10. La lampe crâne

Mêmes composants, même câblage, même programme, même appli. Dans l'appli : Réglages, « Ma lampe », choisis le crâne.

Les fichiers sont dans `boitier_crane`. Taille montée : 109 x 108 x 115 mm.

| Pièce | Couleur | Remarque |
|---|---|---|
| `crane.stl` | blanc, PLA | supports arborescents, y compris à l'intérieur ; parois « Arachne », couches de 0,16 ou 0,2 mm |
| `socle.stl` | brun | sans support |
| `couvercle.stl` | brun | sans support, il porte l'arche des LED |
| `../boitier/cache.stl` | brun, en TPU | le même que pour l'autre lampe |

Le mur du crâne fait 0,6 mm : dans l'aperçu du logiciel, vérifie qu'il est continu avant de lancer. Les supports intérieurs se retirent par l'ouverture du cou, doucement.

1. Colle le ruban sur l'arche du couvercle, une LED à gauche, une en haut, une à droite. Descends les fils le long du pilier et passe-les dans le trou du couvercle **avant de les souder à la carte** : une fois soudée, la carte ne passe plus par le trou.
2. Soude les fils à la carte (section 2). Fixe la carte dans le socle comme sur l'autre lampe, puis pose le couvercle.
3. Descends le crâne sur l'arche, le côté plat du cou vers l'arrière. Il se centre sur la collerette.

**Première connexion** : touche « Connecter », puis le nom de ta lampe. Une lampe déjà prise par un autre téléphone apparaît grisée.

Pour modifier le modèle : `bash boitier_crane/lancer.sh 1`.
