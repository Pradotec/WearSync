# WearSync 0.29.0

**Version de test : jamais essayée sur une vraie montre. Sur un vrai iPhone, seuls l'installation, l'ouverture et la
demande d'accès à Santé sont confirmés.**
*Test version: never tried on a real watch. On a real iPhone, only installing, opening and the Apple Health request are
confirmed.*

## Fichiers / Files

- `WearSync-iOS-…-unsigned.ipa` : app iPhone, à signer avant de l'installer / iPhone app, to be signed before installing.
- `WearSync-WearOS-…apk` : app de la montre / watch app.

[Installation](https://github.com/Pradotec/WearSync/blob/main/docs/INSTALLATION.md)

## Nouveau dans la 0.29.0 / New in 0.29.0

- Reconnexion : la montre ne redemande plus d'association à un iPhone qu'elle connaît, ne prend plus une tablette pour lui, et
  l'iPhone continue d'essayer / Reconnection: the watch no longer asks an iPhone it knows for a new bond, no longer takes a
  tablet for it, and the iPhone goes on trying.
- Si la montre perd la clé de l'iPhone, elle le dit et ouvre les réglages Bluetooth / If the watch loses the iPhone's key, it
  says so and opens the Bluetooth settings.

## Nouveau dans la 0.28.1 / New in 0.28.1

- L'iPhone dit tout de suite que le nouveau cadran est en place / The iPhone says at once that the new face is in use.
- Cadran Rétro : plus de date illisible au repos / Retro face: no unreadable date at rest.

## Nouveau dans la 0.28.0 / New in 0.28.0

- 40 cadrans dessinés pour WearSync : paysages, aiguilles, tactique, cockpit, rétro. On en change d'un toucher, sur la
  montre ou depuis l'iPhone (Fonctions > Cadrans) / 40 watch faces drawn for WearSync: landscapes, hands, tactical,
  cockpit, retro. Changed with a tap, on the watch or from the iPhone (Features > Watch faces).

## Nouveau dans la 0.27.2 / New in 0.27.2

- Les logos des apps sont plus petits, pour tenir en entier dans le cercle de la montre OnePlus / The logos of the apps are
  smaller, to fit whole in the circle of the OnePlus watch.

## Nouveau dans la 0.27.1 / New in 0.27.1

- Sur la montre OnePlus, qui n'affiche que la petite icône des notifications, le logo de chaque app en blanc sur sa
  couleur remplace celui de WearSync / On the OnePlus watch, which shows only the small icon of notifications, the logo of
  each app, white on its colour, replaces WearSync's.

## Nouveau dans la 0.27.0 / New in 0.27.0

- Les vraies icônes des apps de l'iPhone dans les notifications de la montre, à activer dans Notifications. L'iPhone les
  demande à l'App Store d'Apple / The real icons of the iPhone's apps in the notifications of the watch, turned on under
  Notifications. The iPhone asks Apple's App Store for them.
- Sauvegarde et restauration des réglages de l'iPhone / Backup and restore of the iPhone's settings.

## Nouveau dans la 0.26.0 / New in 0.26.0

- Les deux apps sont redessinées : accueil de la montre sans défilement, icônes, vibrations au toucher, anneaux et
  graphiques plus grands ; onglet Fonctions et page de bienvenue sur l'iPhone / Both apps are redrawn: a watch home without
  scrolling, icons, touch vibrations, larger rings and charts; a Features tab and a welcome page on the iPhone.
- Horloge : minuteurs, réveils, chronomètre, heures du monde, sans l'iPhone / Clock: timers, alarms, stopwatch, world
  clocks, without the iPhone.
- Un cadran WearSync, installé depuis la montre à partir de Wear OS 6, deux tuiles et de nouveaux raccourcis de cadran /
  A WearSync watch face, installed from the watch from Wear OS 6, two tiles and new shortcuts for watch faces.
- Silence : la montre ne vibre plus pour les notifications, à la main ou avec une Concentration de l'iPhone / Quiet: the
  watch stops vibrating for notifications, by hand or with a Focus of the iPhone.
- Les listes de l'app Rappels, à cocher même loin de l'iPhone / The lists of the Reminders app, ticked even far from the
  iPhone.
- Eau et minutes de respiration vers Apple Santé, fractionné, moyennes sur 30 et 90 jours / Water and breathing minutes to
  Apple Health, intervals, averages over 30 and 90 days.
- Météo : pluie des deux prochaines heures, soleil, vent, UV / Weather: rain in the next two hours, sun, wind, UV.
- Boussole et lieu mémorisé, lampe torche, calculatrice, lecture à voix haute, tout effacer / Compass and a remembered
  place, flashlight, calculator, reading aloud, clear all.
- Raccourcis d'iOS : afficher un texte sur la montre, y lancer un minuteur, la mettre en silence / iOS Shortcuts: show a text
  on the watch, start a timer there, make it quiet.
- La montre prévient si son heure diffère de celle de l'iPhone / The watch warns when its time differs from the iPhone's.
- Corrigé après une relecture : nuits coupées en deux, notifications effacées qui revenaient, sauts d'horloge / Fixed after a
  review: nights cut in two, cleared notifications that came back, clock jumps.

## Nouveau dans la 0.25.0 / New in 0.25.0

- Un assistant au poignet : Claude, ChatGPT (avec votre propre clé d'API) ou celui de Home Assistant. On dicte, on lit, on
  écoute / An assistant on the wrist: Claude, ChatGPT (with your own API key) or Home Assistant's. Dictate, read, listen.
- Les mails de Gmail, Yahoo et d'autres services IMAP : lire, répondre, archiver, supprimer / Mail from Gmail, Yahoo and other
  IMAP services: read, answer, archive, delete.
- Home Assistant : intensité des lampes, vitesse des ventilateurs, volume, aspirateurs. Les appareils Tuya et Smart Life
  passent par lui / Home Assistant: brightness, fan speed, volume, vacuums. Tuya and Smart Life devices go through it.

## Nouveau dans la 0.24.0 / New in 0.24.0

- La montre devient la télécommande d'un ordinateur ou d'un téléviseur : diapositives, musique, pavé tactile, si elle
  l'autorise / The watch controls a computer or a television: slides, music, touchpad, if it allows it.
- Elle remarque une marche ou une course et propose de l'enregistrer (à activer) / It notices a walk or a run and offers to
  record it (off at first).
- VO2 max et fréquence respiratoire vers Apple Santé, si la montre les mesure / VO2 max and respiratory rate to Apple
  Health, if the watch measures them.
- Transcription des notes vocales sur l'iPhone, sans serveur / Voice notes written down on the iPhone, without a server.
- Corrigé après deux relectures : la montre devenait muette au-delà de 50 notifications en attente ; un fichier coupé par une
  batterie vide bloquait l'app ; un enregistrement refusé par Santé retenait les suivants ; l'iPhone oubliait la montre
  s'il lançait l'app avant son premier déverrouillage / Fixed after two reviews: the watch went silent beyond 50 waiting
  notifications; a file cut short by an empty battery blocked the app; data refused by Health held back the next ones; the
  iPhone forgot the watch if it started the app before its first unlock.
- Corrigé aussi : l'app iPhone pouvait se fermer quand on touchait sa notification ; un iPhone perdu ne sonnait plus après une
  coupure ; un bouton « Autoriser » sans effet après deux refus ; l'écran allumé pendant tout un appel ; des rappels du jour
  marqués en retard ; les touches répétées d'un thermostat / Also fixed: the iPhone app could close when its notification was
  tapped; a lost iPhone no longer rang after a cut; an "Allow" button without effect after two refusals; the screen lit during
  a whole call; reminders of the day marked overdue; repeated presses on a thermostat.

## Nouveau dans la 0.23.0 / New in 0.23.0

- Notes vocales : enregistrées sur la montre, même loin de l'iPhone, puis copiées dans WearSync sur l'iPhone, où elles
  s'écoutent et se partagent / Voice notes: recorded on the watch, even far from the iPhone, then copied to WearSync on the
  iPhone, where they can be played and shared.

## Nouveau dans la 0.22.0 / New in 0.22.0

- Home Assistant depuis la montre : lampes, scènes, volets, chauffage, capteurs. L'iPhone parle à votre serveur, et la clé n'en
  sort pas / Home Assistant from the watch: lights, scenes, covers, heating, sensors. The iPhone talks to your server, and the
  key never goes to the watch.
- Itinéraires GPX à suivre pendant une sortie, sans l'iPhone : direction, distance, tracé, vibration si vous le quittez /
  GPX routes to follow during a workout, without the iPhone: direction, distance, line, and a vibration when you leave it.
- Le bilan de la montre ne dit plus « pas de GPS » quand elle ne fait que ne pas l'annoncer / The check of the watch no longer
  says there is no GPS when the watch merely does not announce one.

## Nouveau dans la 0.21.0 / New in 0.21.0

- Un appel qui arrive juste après un message s'affiche enfin, au lieu d'un résumé vide / A call that comes just after a
  message is shown at last, instead of an empty summary.
- Codes de connexion (2FA) calculés par la montre, visibles seulement si elle a un verrouillage / Login codes (2FA) worked
  out by the watch, shown only if it has a screen lock.
- Entraînement : allure du moment, dénivelé, séries et repos en musculation, kilomètres annoncés à voix haute / Workouts:
  current pace, ascent, sets and rest for strength, spoken kilometres.
- Essayé aussi sur l'émulateur de Wear OS 7.1. Cette version réserve les appels de la montre à un téléphone Android : ceux de
  l'iPhone s'affichent, mais leur son reste sur l'iPhone / Also tried on the emulator of Wear OS 7.1. It keeps the calls of
  the watch for an Android phone: those of the iPhone show, but their sound stays on the iPhone.

## Nouveau dans la 0.20.0 / New in 0.20.0

- « Bilan de la montre » : la montre vérifie elle-même ce qui marche, pour décider de la garder ou de la renvoyer. À partager
  depuis l'iPhone / "Does this watch suit me?": the watch checks itself what works, to decide whether to keep it. Shared
  from the iPhone.
- [Guide du premier jour](https://github.com/Pradotec/WearSync/blob/main/docs/PREMIER-JOUR.md) / A plan for the first day,
  in French.

## Nouveau dans la 0.19.0 / New in 0.19.0

Les deux apps sont nécessaires / Needs both apps:

- Cartes de fidélité et billets sur la montre, en plein écran et sans l'iPhone. Scannez-les, choisissez une capture d'écran
  ou tapez leur numéro / Loyalty cards and tickets on the watch, full screen and without the iPhone. Scan them, choose a
  screenshot or type their number.
- Accès direct à Google Wallet, s'il est sur la montre. WearSync ne peut pas payer lui-même / A shortcut to Google Wallet,
  if the watch has it. WearSync cannot pay by itself.
- Les codes sont dessinés avec ZXing (licence Apache 2.0) / Codes are drawn with ZXing (Apache License 2.0).

## Nouveau dans la 0.18.0 / New in 0.18.0

Les deux apps sont nécessaires / Needs both apps:

- Météo sur la montre et sur son cadran, si vous l'activez dans les réglages de l'app iPhone. Votre position, arrondie à
  environ 10 km, va alors à Open-Meteo / Weather on the watch and its face, if you turn it on in the iPhone app's settings.
  Your position, rounded to about 10 km, then goes to Open-Meteo.

## Nouveau dans la 0.17.0 / New in 0.17.0

- iPhone : de vieux rappels jamais cochés ne cachent plus les prochains rendez-vous sur la montre / iPhone: old reminders
  left undone no longer hide the coming events on the watch.
- L'app de la montre n'a pas changé / The watch app has not changed.

## Nouveau dans la 0.16.0 / New in 0.16.0

Les deux apps / Both apps:

- iPhone : « Afficher sur la montre », dans Santé, retirait l'autorisation d'enregistrer le sommeil, les pas et le cœur /
  iPhone: "Show on watch", in Health, took back the permission to save sleep, steps and heart rate.
- iPhone : la dernière nuit s'affiche même sans aucun pas dans la journée / iPhone: last night shows even without any step
  today.
- Montre : boutons centrés, lisibles jusqu'au bord rond / Watch: centred buttons, readable up to the round edge.

Si vous aviez activé « Afficher sur la montre » avec une version précédente, vérifiez dans l'app Santé (votre photo > Apps >
WearSync) que tout est autorisé. / If you had turned "Show on watch" on with an earlier version, check in the Health app
(your picture > Apps > WearSync) that everything is allowed.

## Nouveau dans la 0.15.0 / New in 0.15.0

Connexion Bluetooth de l'iPhone, corrigée après relecture ; pas encore essayée sur un vrai appareil / Bluetooth link of
the iPhone, fixed after a review; not tried on a real device yet:

- Les longs envois (agenda, aperçu photo) ne dépassent plus la taille permise, ce qui pouvait couper la connexion / Long
  transfers (calendar, camera preview) stay within the allowed size, which could break the link.
- Une association refusée ou ratée n'est plus redemandée sans fin / A refused or failed pairing is no longer asked for
  endlessly.
- Reprise après un redémarrage du Bluetooth par iOS / Recovery after iOS restarts Bluetooth.
- L'app de la montre n'a pas changé / The watch app has not changed.

## Nouveau dans la 0.14.0 / New in 0.14.0

- iPhone : l'accueil propose les premières étapes, dont celles possibles sans la montre / iPhone: the home screen lists
  the first steps, including those possible without the watch.
- L'app de la montre n'a pas changé / The watch app has not changed.

## Nouveau dans la 0.13.0 / New in 0.13.0

- « Ma semaine » : touchez un entraînement pour revoir ses kilomètres et ses zones cardiaques / "My week": tap a workout
  to see its kilometres and heart zones again.
- L'app iPhone n'a pas changé / The iPhone app has not changed.

## Nouveau dans la 0.12.0 / New in 0.12.0

- Entraînement : temps et vibration à chaque kilomètre, tous les cinq à vélo / Workouts: time and vibration at every
  kilometre, every five by bike.
- Zones cardiaques pendant l'effort et dans le bilan, une fois votre maximum réglé dans Activité > Objectifs / Heart
  zones during the workout and in its summary, once you set your maximum in Activity > Goals.
- L'app iPhone n'a pas changé / The iPhone app has not changed.

## Nouveau dans la 0.11.0 / New in 0.11.0

- Écran d'appel refait pour les montres rondes : « Refuser » et « Accepter » côte à côte / Call screen redone for round
  watches: decline and accept side by side.
- En option, avec une commande ADB : l'appel s'affiche aussi par-dessus les autres apps. Voir l'installation / Optional,
  with one ADB command: calls also show over other apps. See the installation page.
- L'app iPhone n'a pas changé / The iPhone app has not changed.

## Nouveau dans la 0.10.0 / New in 0.10.0

- « Ma semaine » sur la montre : pas et minutes actives des sept derniers jours, et derniers entraînements / "My week" on
  the watch: steps and active minutes of the last seven days, and the last workouts.
- Siri et l'app Raccourcis, sur l'iPhone : faire sonner la montre, connaître sa batterie / Siri and Shortcuts on the
  iPhone: ring the watch, get its battery level.
- Le premier message d'une app ne vibre plus deux fois / The first message of an app no longer vibrates twice.
- Un appel reçu écran éteint s'affiche une fois la montre réveillée ; elle vibre aussitôt / A call received with the
  screen off is shown once the watch is awake; it vibrates at once.
- Limite connue : quand une autre app est ouverte sur la montre, un appel vibre et montre seulement une icône en bas ;
  la toucher ouvre l'appel (vu sur la montre virtuelle) / Known limit: over another app, a call vibrates and only shows
  an icon at the bottom; tapping it opens the call (seen on the emulated watch).

## Nouveau dans la 0.9.0 / New in 0.9.0

- Nouveau message depuis la montre, à un contact de l'iPhone. C'est l'iPhone qui l'envoie, avec Messages / New message
  from the watch, to a contact of the iPhone. The iPhone sends it, with Messages.
- Rappels ajoutés depuis la montre, à la voix ou au clavier / Reminders added from the watch, spoken or typed.
- Alertes de batterie faible : celle de l'iPhone sur la montre, celle de la montre sur l'iPhone si vous l'activez / Low
  battery warnings: the iPhone's on the watch, and the watch's on the iPhone if you turn it on.
- Vibrations d'une app coupées pour une heure ou la journée, depuis une notification / Mute an app for an hour or the
  day, from a notification.
- Mesure du cœur à la demande, sans valeur médicale / Heart rate on demand, without medical value.

Les rappels demandent les deux nouvelles apps. / Reminders need both new apps.

## Nouveau dans la 0.8.0 / New in 0.8.0

- Télécommande photo : la montre montre ce que voit l'iPhone et déclenche, tout de suite ou après 3 secondes. WearSync
  doit être ouverte sur l'iPhone / Camera remote: the watch shows what the iPhone sees and takes the photo, at once or
  after 3 seconds. WearSync must be open on the iPhone.
- Rappels de santé, désactivés au départ : se lever, respirer, cœur élevé au repos. Sans valeur médicale / Health
  reminders, off at first: stand up, breathe, high heart rate at rest. Without medical value.
- Séances de respiration guidées par des vibrations / Breathing sessions guided by vibrations.
- Réponses rapides personnalisées, dans l'app iPhone, Notifications > Réponses rapides / Your own short answers, in the
  iPhone app, Notifications > Short answers.

La photo et les réponses demandent les deux nouvelles apps. / The camera and the answers need both new apps.

## Nouveau dans la 0.7.0 / New in 0.7.0

- Résumé de l'app Santé sur la montre : pas, distance, cœur, dernière nuit et énergie, toutes sources confondues. À
  activer dans l'app iPhone, Santé > Afficher sur la montre / Apple Health summary on the watch: steps, distance, heart
  rate, last night and energy, from every source. Turned on in the iPhone app, Health > Show on watch.

Cette nouveauté demande les deux nouvelles apps. / This needs both new apps.

## Nouveau dans la 0.6.0 / New in 0.6.0

- Les appels passés depuis la montre sont expérimentaux : Wear OS ne propose pas toujours l'iPhone pour appeler, et
  l'iPhone doit être le seul téléphone associé à la montre / Calls placed from the watch are experimental: Wear OS does
  not always offer the iPhone as a line, and the iPhone must be the only phone paired with the watch.
- Appels passés depuis la montre : contacts, favoris, appels récents, clavier, et rappel d'un appel manqué. C'est
  l'iPhone qui appelle, s'il utilise la montre comme kit mains libres / Calls placed from the watch: contacts,
  favourites, recent calls, keypad, and calling back. The iPhone dials, if it uses the watch as a hands-free device.

L'app iPhone n'a pas changé depuis la 0.5.0. / The iPhone app has not changed since 0.5.0.

## Nouveau dans la 0.5.0 / New in 0.5.0

- Entraînements enregistrés par WearSync : 12 activités, avec cœur, distance, allure, calories et parcours GPS, envoyés
  dans l'app Santé / Workouts recorded by WearSync: 12 kinds, with heart rate, distance, pace, energy and GPS route.
- Anneaux d'activité sur la montre : pas, minutes actives, heures avec mouvement, avec objectifs réglables / Activity
  rings on the watch: steps, active minutes, moving hours, with goals.
- Les pas du jour sur les cadrans qui l'acceptent / Today's steps on watch faces that accept them.

Ces nouveautés demandent aussi la nouvelle app iPhone pour l'envoi vers Santé. / Saving to Health needs the new iPhone app.

## Nouveau dans la 0.4.0 / New in 0.4.0

- Agenda et rappels de l'iPhone sur la montre, à activer dans l'app iPhone ; un rappel peut y être terminé / The
  iPhone's calendar and reminders on the watch, turned on in the iPhone app; reminders can be completed there.
- Batterie de l'iPhone et prochain rendez-vous sur les cadrans qui l'acceptent, et une tuile / iPhone battery and next
  event on watch faces that accept them, and a tile.
- iPhone oublié : la montre vibre quand il reste hors de portée, à activer dans ses réglages / iPhone left behind: the
  watch vibrates when it stays out of reach, turned on in its settings.

## Corrigé dans la 0.3.1 / Fixed in 0.3.1

Trouvé en essayant l'app dans une montre virtuelle Wear OS 6, avec un faux iPhone. / Found in an emulated watch.

- Un appel pouvait vibrer sans s'afficher, montre en veille ou juste après un message / A call could ring without
  showing, with the watch at rest or right after a message.
- La première notification d'une app pouvait ne pas vibrer / An app's first notification could stay silent.
- Un très long message pouvait arriver vide / A very long message could arrive empty.

## Nouveautés / Changes

- Notifications de l'iPhone sur la montre, avec ou sans l'app iPhone / iPhone notifications, with or without the iPhone app.
- Nouveau : répondre depuis la montre aux messages de l'app Messages, à une personne à la fois / New: reply to Messages
  from the watch, to one person at a time.
- Appels : vibration continue, écran d'appel, et son des appels téléphoniques sur la montre quand iOS l'accepte comme
  kit mains libres / Calls: ringing, call screen, and phone call sound on the watch when iOS accepts it as hands-free.
- Musique : morceau en cours, lecture, pause, pistes, volume / Music: current track, playback, volume.
- Santé : les mesures de la montre vont dans l'app Santé, le sommeil seulement si la montre le partage / Health: watch
  measurements go to Apple Health, sleep only if the watch shares it.
- Batteries et recherche des deux appareils / Batteries and finding either device.
- Les deux apps sont en français et en anglais / Both apps are in French and English.

L'APK est signé avec une clé temporaire : pour mettre à jour, il faudra peut-être désinstaller l'ancienne version, puis
refaire l'association. / The APK has a temporary key: updating may require uninstalling the old one and pairing again.
