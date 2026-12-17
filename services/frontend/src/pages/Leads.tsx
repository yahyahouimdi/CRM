import { useState, type FormEvent } from "react";
import { api, formatDate } from "../api";
import { ErrorBanner } from "../components/ErrorBanner";
import { useApi } from "../hooks";
import type { Customer, Lead, Page } from "../types";

const SOURCES = { WEBSITE: "Site web", REFERRAL: "Recommandation", EVENT: "Événement", COLD_CALL: "Prospection", OTHER: "Autre" };
const STATUS = { NEW: "Nouveau", CONVERTED: "Converti", DISQUALIFIED: "Disqualifié" };

export function LeadsPage() {
  const { data, error, reload } = useApi<Lead[]>("/leads");
  const customers = useApi<Page<Customer>>("/customers?size=100");
  const [actionError, setActionError] = useState<string | null>(null);
  const [form, setForm] = useState({ title: "", companyName: "", contactName: "", source: "WEBSITE" });

  const run = async (fn: () => Promise<unknown>) => {
    try {
      await fn();
      setActionError(null);
      void reload();
    } catch (err) {
      setActionError((err as Error).message);
    }
  };

  const convert = (lead: Lead) => {
    const customerId = prompt("Id du client existant (voir la liste des clients) :",
      String(customers.data?.content.find((c) => c.name === lead.companyName)?.id ?? ""));
    const amount = customerId && prompt("Montant estimé (TND) :", "10000");
    if (customerId && amount) {
      void run(() => api(`/leads/${lead.id}/convert`, { method: "POST", body: { customerId: Number(customerId), amount: Number(amount) } }));
    }
  };

  const create = (e: FormEvent) => {
    e.preventDefault();
    void run(async () => {
      await api("/leads", { method: "POST", body: form });
      setForm({ title: "", companyName: "", contactName: "", source: "WEBSITE" });
    });
  };

  return (
    <section>
      <h1>Leads</h1>
      <ErrorBanner message={error ?? actionError} />
      <table className="table">
        <thead><tr><th>Intitulé</th><th>Entreprise</th><th>Source</th><th>Statut</th><th>Créé le</th><th /></tr></thead>
        <tbody>
          {data?.map((l) => (
            <tr key={l.id}>
              <td>{l.title}</td><td>{l.companyName ?? "—"}</td><td>{SOURCES[l.source as keyof typeof SOURCES] ?? l.source}</td>
              <td>{STATUS[l.status]}</td><td>{formatDate(l.createdAt)}</td>
              <td>{l.status === "NEW" && (<>
                <button className="small" onClick={() => convert(l)}>Convertir</button>{" "}
                <button className="small" onClick={() => run(() => api(`/leads/${l.id}/disqualify`, { method: "POST" }))}>Disqualifier</button>
              </>)}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <form className="card inline-form" onSubmit={create}>
        <h2>Nouveau lead</h2>
        <input placeholder="Intitulé *" value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} required />
        <input placeholder="Entreprise" value={form.companyName} onChange={(e) => setForm({ ...form, companyName: e.target.value })} />
        <input placeholder="Contact" value={form.contactName} onChange={(e) => setForm({ ...form, contactName: e.target.value })} />
        <select value={form.source} onChange={(e) => setForm({ ...form, source: e.target.value })}>
          {Object.entries(SOURCES).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
        <button className="primary">Créer</button>
      </form>
    </section>
  );
}
