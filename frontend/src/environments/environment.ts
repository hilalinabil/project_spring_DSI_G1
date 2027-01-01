/**
 * Runtime settings. In development the Angular dev server proxies /api to the
 * gateway (proxy.conf.json), so the API is same-origin and apiUrl stays empty.
 */
export const environment = {
  /** Prefix of API calls ('' = same origin, e.g. behind the dev proxy or a reverse proxy). */
  apiUrl: '',
  /** Keycloak realm (OpenID Connect issuer). */
  authority: 'http://localhost:8180/realms/ticketflow',
  /** Public client: authorization code flow with PKCE, no secret. */
  clientId: 'ticketflow-web',
  /** Display currency of prices (the API sends plain amounts). */
  currency: 'MAD',
};
