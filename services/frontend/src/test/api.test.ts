import { api, ApiError, tokenStore } from "../api";

describe("client API", () => {
  afterEach(() => {
    vi.restoreAllMocks();
    tokenStore.clear();
  });

  it("ajoute le JWT et préfixe /api/v1", async () => {
    tokenStore.set("jeton");
    const fetchMock = vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response('{"ok":true}', { status: 200 }));
    await expect(api("/customers")).resolves.toEqual({ ok: true });
    const [url, init] = fetchMock.mock.calls[0];
    expect(url).toBe("/api/v1/customers");
    expect((init?.headers as Record<string, string>).Authorization).toBe("Bearer jeton");
  });

  it("transforme un Problem Details (RFC 7807) en ApiError lisible", async () => {
    vi.spyOn(globalThis, "fetch").mockResolvedValue(new Response(
      JSON.stringify({ title: "Données invalides", detail: "Un ou plusieurs champs sont invalides", errors: { name: "obligatoire" } }),
      { status: 400, headers: { "Content-Type": "application/problem+json" } }));
    const error = (await api("/customers", { method: "POST", body: {} }).catch((e: unknown) => e)) as ApiError;
    expect(error).toBeInstanceOf(ApiError);
    expect(error.message).toBe("Un ou plusieurs champs sont invalides");
    expect(error.errors).toEqual({ name: "obligatoire" });
  });
});
