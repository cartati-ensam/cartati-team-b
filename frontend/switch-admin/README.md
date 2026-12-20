# switch-admin

Page légère d’administration du `switch-service` pour CFL-101.

Elle doit être servie derrière `gateway-service`. Le gateway authentifie le JWT,
refuse les rôles autres que `ENSEIGNANT`, puis route les appels vers `switch-service`.
La page n’envoie donc pas elle-même `X-User-Id` et ne contacte jamais la base.

Endpoints utilisés :

```text
GET    /api/admin/fault-mode
PUT    /api/admin/fault-mode/{faultType}
DELETE /api/admin/fault-mode
GET    /api/admin/fault-mode/journal
```

Pour un aperçu local sans serveur frontend, lancer un serveur statique depuis ce
dossier, puis ouvrir la page avec une session authentifiée sur le gateway. Le
proxy de développement devra rediriger `/api` vers `http://localhost:8080`.
