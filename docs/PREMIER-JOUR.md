# Le premier jour avec la montre

But : savoir en 24 heures si la montre convient, tant qu'elle peut être renvoyée. Rien ici n'a encore été essayé sur une
OnePlus Watch 4.

## Avant qu'elle arrive

- [ ] Elle est achetée avec un droit de retour, et le vendeur dit ce qu'il accepte pour une montre déjà allumée.
- [ ] C'est la version européenne. Le vendeur confirme que Google Wallet paie en France.
- [ ] Un téléphone Android est prêté pour une heure ou deux.
- [ ] WearSync est installé et prêt sur l'iPhone : Santé, agenda, cartes, réponses rapides.
- [ ] La montre actuelle reste en service.

## 1. Première configuration, avec le téléphone Android prêté

1. Garder l'emballage intact, et noter le modèle exact.
2. Configurer la montre avec l'app de OnePlus, puis installer les mises à jour.
3. Sur la montre, ajouter un verrouillage de l'écran et votre compte Google personnel.
4. Ouvrir Google Wallet, ajouter une carte, et faire **un vrai paiement**.
5. **Ne pas dissocier le téléphone Android tout de suite** : cela efface peut-être la montre, carte comprise. Couper d'abord
   seulement son Bluetooth, et continuer avec l'iPhone.

## 2. WearSync

1. Installer l'app sur la montre : [INSTALLATION.md](INSTALLATION.md#watch).
2. L'ouvrir, accepter les autorisations, toucher « Associer l'iPhone ».
3. Sur l'iPhone, WearSync > Accueil > Associer votre montre, choisir la montre, accepter sur les deux dans les 30 secondes.
4. Autoriser « Partager les notifications système » quand iOS le demande.

## 3. Les essais, dans cet ordre

| Essai | Réussi si |
| --- | --- |
| Un message, iPhone verrouillé | il s'affiche et vibre en quelques secondes |
| Un appel | la montre vibre, et « Refuser » marche |
| Une heure hors de portée, puis retour | la connexion revient seule, et rien n'est perdu |
| Une marche de 10 minutes avec Entraînement | elle arrive dans l'app Santé |
| Une carte de fidélité | une vraie caisse la lit |
| Un paiement, iPhone associé | il passe encore |
| **Une nuit entière** | le sommeil apparaît dans l'app Santé le matin |

## 4. Décider

Sur la montre, WearSync > Réglages > **Bilan de la montre**. Le même bilan est sur l'iPhone, dans Accueil > votre montre, où il peut se
partager. Il ne contient ni nom, ni numéro, ni adresse.

- **La renvoyer** si le Bluetooth ou les notifications ont un ✕, ou si le sommeil en a un et qu'il est indispensable.
- **Encore un jour** s'il reste des « ? » : ils demandent un message, un appel ou une nuit.
- **La garder** si ce qui compte pour vous est à ✓, en acceptant les « ! ».

Certaines choses resteront impossibles quel que soit le bilan : voir
[ROADMAP.md](ROADMAP.md#not-possible-with-public-apis).
