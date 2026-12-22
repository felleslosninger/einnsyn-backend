# Authentication

Use `GET /me` to check the caller's identity.

## API key

Set `API_KEY` to a key with one of these access levels.

- `write` (default) grants the permissions of the linked user (`Bruker`) or organization (`Enhet`). Organization access includes subunits.
- `public` grants the same access as an anonymous request.

```sh
curl https://api.einnsyn.no/me -H "API-KEY: $API_KEY"
```

## User login

Exchange the user's email and password for a bearer token.

```sh
curl https://api.einnsyn.no/auth/token \
  -H "Content-Type: application/json" \
  -d '{"username": "user@example.com", "password": "password"}'
```

Set `TOKEN` to the value of `token` in the response.

```sh
curl https://api.einnsyn.no/me -H "Authorization: Bearer $TOKEN"
```

## API key with a bearer token

- The **API key** identifies the application for rate limiting. The reverse proxy allows more requests for high-volume keys.
- The **bearer token** alone determines the caller's identity and permissions.

The API returns `401` if either credential is invalid or the request includes `ACTING-AS`.

```sh
curl https://api.einnsyn.no/me \
  -H "API-KEY: $API_KEY" \
  -H "Authorization: Bearer $TOKEN"
```

## Ansattporten

Employees can use an [Ansattporten](https://docs.digdir.no/docs/idporten/oidc/ansattporten_guide.html) bearer token to act on behalf of public bodies. Each authorized organization number (`orgnummer`) grants write access to the matching verified `Enhet` and its subunits.

`GET /me` returns the first verified match. If none exists, it returns the first authorized `orgnummer`.

### Self-registration

- If `/me` returns no `id`, the organization is unregistered. Use `POST /enhet` to register it under a top node if `application.ansattporten.allowSelfRegistration` is enabled.
- If `/me` returns an `id`, check `verified` with `GET /enhet/{id}`.

Until verification, only the organization and admins can view or update the record. The organization cannot publish data, create API keys or add subunits.

Self-registration sends a verification request to `application.enhet.verificationNotificationEmail` if configured. An admin approves the registration by setting `verified` to `true`. Enabling `application.ansattporten.autoVerifySelfRegistration` skips the email and verifies the organization immediately.
