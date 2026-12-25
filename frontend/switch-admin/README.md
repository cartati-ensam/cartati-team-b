# switch-admin

Page légère d’administration du `switch-service` pour CFL-101.

Elle se connecte d’abord avec `POST /api/auth/login` via `gateway-service`, conserve
le `accessToken` uniquement en mémoire, puis envoie `Authorization: Bearer <token>`
pour chaque appel. La gateway refuse les rôles autres que `ENSEIGNANT`, puis route
les appels vers `switch-service`. La page n’envoie donc pas elle-même `X-User-Id`
et ne contacte jamais la base.

Endpoints utilisés :

```text
GET    /api/admin/fault-mode
PUT    /api/admin/fault-mode/{faultType}
DELETE /api/admin/fault-mode
GET    /api/admin/fault-mode/journal
```

Pour un aperçu local, depuis la racine du dépôt, lancer :

```bash
npx serve -l 4201 frontend/switch-admin
```

Puis ouvrir `http://localhost:4201`. La page appelle directement la gateway sur
`http://localhost:8080`; aucun proxy de développement n’est utilisé. La gateway
doit autoriser `http://localhost:4201` dans ses origines CORS.

En ligne (Vercel), la page appelle la gateway publique `https://159-173-84-247.sslip.io`
(choix fait dans `app.js` selon le nom d’hôte) ; l’adresse Vercel doit être dans
`CORS_ALLOWED_ORIGINS` sur le serveur.
