import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { api } from "../api";
import { ErrorBanner } from "../components/ErrorBanner";
import { useApi } from "../hooks";
import type { Customer, Page } from "../types";

export function CustomersPage() {
  const [query, setQuery] = useState("");
  const [page, setPage] = useState(0);
  const { data, error, reload } = useApi<Page<Customer>>(`/customers?q=${encodeURIComponent(query)}&page=${page}&size=10`);
  const [form, setForm] = useState({ name: "", industry: "", city: "", email: "", phone: "" });
  const [formError, setFormError] = useState<string | null>(null);

  const create = async (e: FormEvent) => {
    e.preventDefault();
    try {
      await api("/customers", { method: "POST", body: Object.fromEntries(Object.entries(form).map(([k, v]) => [k, v || null])) });
      setForm({ name: "", industry: "", city: "", email: "", phone: "" });
      setFormError(null);
      void reload();
    } catch (err) {
      setFormError((err as Error).message);
    }
  };

  return (
    <section>
      <div className="page-head">
        <h1>Clients</h1>
        <input placeholder="Rechercher (nom, ville, secteur)" value={query} onChange={(e) => { setQuery(e.target.value); setPage(0); }} />
      </div>
      <ErrorBanner message={error} />
      <table className="table">
        <thead><tr><th>Nom</th><th>Secteur</th><th>Ville</th><th className="num">Contacts</th></tr></thead>
        <tbody>
          {data?.content.map((c) => (
            <tr key={c.id}>
              <td><Link to={`/customers/${c.id}`}>{c.name}</Link></td><td>{c.industry ?? "—"}</td>
              <td>{c.city ?? "—"}</td><td className="num">{c.contactCount}</td>
            </tr>
          ))}
        </tbody>
      </table>
      {data && (
        <div className="pager">
          <button disabled={page === 0} onClick={() => setPage(page - 1)}>Précédent</button>
          <span className="muted">Page {data.page + 1} / {Math.max(1, data.totalPages)} · {data.totalElements} clients</span>
          <button disabled={page + 1 >= data.totalPages} onClick={() => setPage(page + 1)}>Suivant</button>
        </div>
      )}
      <form className="card inline-form" onSubmit={create}>
        <h2>Nouveau client</h2>
        <input placeholder="Raison sociale *" value={form.name} onChange={(e) => setForm({ ...form, name: e.target.value })} required />
        <input placeholder="Secteur" value={form.industry} onChange={(e) => setForm({ ...form, industry: e.target.value })} />
        <input placeholder="Ville" value={form.city} onChange={(e) => setForm({ ...form, city: e.target.value })} />
        <input placeholder="E-mail" type="email" value={form.email} onChange={(e) => setForm({ ...form, email: e.target.value })} />
        <input placeholder="Téléphone" value={form.phone} onChange={(e) => setForm({ ...form, phone: e.target.value })} />
        <button className="primary">Créer</button>
        <ErrorBanner message={formError} />
      </form>
    </section>
  );
}
