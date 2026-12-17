// Client HTTP : toutes les requêtes passent par /api/v1/... (Istio Ingress Gateway en
// Kubernetes, Nginx en Docker Compose) avec le JWT de l'utilisateur.
const TOKEN_KEY = "crm.token";

export class ApiError extends Error {
  constructor(public status: number, message: string, public errors?: Record<string, string>) {
    super(message);
  }
}

export const tokenStore = {
  get: () => sessionStorage.getItem(TOKEN_KEY),
  set: (token: string) => sessionStorage.setItem(TOKEN_KEY, token),
  clear: () => sessionStorage.removeItem(TOKEN_KEY),
};

let onUnauthorized: () => void = () => {};
export function setUnauthorizedHandler(handler: () => void) {
  onUnauthorized = handler;
}

export async function api<T>(path: string, options: { method?: string; body?: unknown } = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  const token = tokenStore.get();
  if (token) headers.Authorization = `Bearer ${token}`;
  if (options.body !== undefined) headers["Content-Type"] = "application/json";

  const response = await fetch(`/api/v1${path}`, {
    method: options.method ?? "GET",
    headers,
    body: options.body !== undefined ? JSON.stringify(options.body) : undefined,
  });

  if (response.status === 401 && token) onUnauthorized();
  if (!response.ok) {
    // Les services répondent en Problem Details (RFC 7807) : on affiche detail + erreurs de champs
    let message = `Erreur ${response.status}`;
    let errors: Record<string, string> | undefined;
    try {
      const problem = await response.json();
      message = problem.detail || problem.title || message;
      errors = problem.errors;
    } catch {
      /* corps non JSON */
    }
    throw new ApiError(response.status, message, errors);
  }
  if (response.status === 204 || response.status === 202) return undefined as T;
  const text = await response.text();
  return (text ? JSON.parse(text) : undefined) as T;
}

export const formatMoney = (amount: number, currency = "TND") =>
  new Intl.NumberFormat("fr-TN", { style: "currency", currency, maximumFractionDigits: 0 }).format(amount);

export const formatDate = (iso?: string) =>
  iso ? new Intl.DateTimeFormat("fr-FR", { dateStyle: "medium", timeStyle: iso.length > 10 ? "short" : undefined }).format(new Date(iso)) : "—";
