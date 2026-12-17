import { useState, type FormEvent } from "react";
import { api, formatDate } from "../api";
import { useAuth } from "../auth";
import { ErrorBanner } from "../components/ErrorBanner";
import { useApi } from "../hooks";
import type { Activity, Customer, Page } from "../types";

const TYPES = { TASK: "Tâche", CALL: "Appel", MEETING: "Rendez-vous", NOTE: "Note" };

export function ActivitiesPage() {
  const { user } = useAuth();
  const [mineOnly, setMineOnly] = useState(true);
  const { data, error, reload } = useApi<Activity[]>(mineOnly ? `/activities?ownerId=${user?.id}` : "/activities");
  const customers = useApi<Page<Customer>>("/customers?size=100");
  const [actionError, setActionError] = useState<string | null>(null);
  const [form, setForm] = useState({ type: "TASK", subject: "", customerId: "", dueAt: "" });
  const customerName = (id?: number) => customers.data?.content.find((c) => c.id === id)?.name ?? (id ? `#${id}` : "—");

  const run = async (fn: () => Promise<unknown>) => {
    try {
      await fn();
      setActionError(null);
      void reload();
    } catch (err) {
      setActionError((err as Error).message);
    }
  };

  const create = (e: FormEvent) => {
    e.preventDefault();
    void run(async () => {
      await api("/activities", { method: "POST", body: {
        type: form.type, subject: form.subject, customerId: Number(form.customerId),
        dueAt: form.dueAt ? new Date(form.dueAt).toISOString() : null } });
      setForm({ type: "TASK", subject: "", customerId: "", dueAt: "" });
    });
  };

  return (
    <section>
      <div className="page-head">
        <h1>Activités</h1>
        <label className="inline"><input type="checkbox" checked={mineOnly} onChange={(e) => setMineOnly(e.target.checked)} /> Mes activités</label>
      </div>
      <ErrorBanner message={error ?? actionError} />
      <table className="table">
        <thead><tr><th>Type</th><th>Objet</th><th>Client</th><th>Échéance</th><th>Statut</th><th /></tr></thead>
        <tbody>
          {data?.map((a) => (
            <tr key={a.id} className={a.completed ? "done" : ""}>
              <td>{TYPES[a.type]}</td><td>{a.subject}</td><td>{customerName(a.customerId)}</td>
              <td>{formatDate(a.dueAt)}</td><td>{a.completed ? "Terminée" : "À faire"}</td>
              <td>{!a.completed && a.type !== "NOTE" &&
                <button className="small" onClick={() => run(() => api(`/activities/${a.id}/complete`, { method: "POST" }))}>Terminer</button>}</td>
            </tr>
          ))}
        </tbody>
      </table>
      <form className="card inline-form" onSubmit={create}>
        <h2>Nouvelle activité</h2>
        <select value={form.type} onChange={(e) => setForm({ ...form, type: e.target.value })}>
          {Object.entries(TYPES).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
        </select>
        <input placeholder="Objet *" value={form.subject} onChange={(e) => setForm({ ...form, subject: e.target.value })} required />
        <select value={form.customerId} onChange={(e) => setForm({ ...form, customerId: e.target.value })} required>
          <option value="">Client *</option>
          {customers.data?.content.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select>
        {form.type !== "NOTE" && <input type="datetime-local" value={form.dueAt} onChange={(e) => setForm({ ...form, dueAt: e.target.value })} />}
        <button className="primary">Créer</button>
      </form>
    </section>
  );
}
