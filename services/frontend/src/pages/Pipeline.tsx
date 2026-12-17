import { useState, type FormEvent } from "react";
import { api, formatDate, formatMoney } from "../api";
import { ErrorBanner } from "../components/ErrorBanner";
import { useApi } from "../hooks";
import { STAGE_LABELS, STAGES, type Customer, type Opportunity, type Page, type Stage } from "../types";

const NEXT: Partial<Record<Stage, Stage>> = { NEW: "QUALIFIED", QUALIFIED: "PROPOSAL", PROPOSAL: "NEGOTIATION" };

/** Pipeline commercial en colonnes (une par étape). Chaque changement d'étape publie un événement. */
export function PipelinePage() {
  const { data, error, reload } = useApi<Opportunity[]>("/opportunities");
  const customers = useApi<Page<Customer>>("/customers?size=100");
  const [actionError, setActionError] = useState<string | null>(null);
  const [form, setForm] = useState({ title: "", customerId: "", amount: "", expectedCloseDate: "" });

  const move = async (o: Opportunity, stage: Stage) => {
    const lostReason = stage === "LOST" ? prompt("Motif de la perte ?") ?? undefined : undefined;
    try {
      await api(`/opportunities/${o.id}/stage`, { method: "PATCH", body: { stage, lostReason } });
      setActionError(null);
      void reload();
    } catch (err) {
      setActionError((err as Error).message);
    }
  };

  const create = async (e: FormEvent) => {
    e.preventDefault();
    try {
      await api("/opportunities", { method: "POST", body: {
        title: form.title, customerId: Number(form.customerId), amount: Number(form.amount),
        expectedCloseDate: form.expectedCloseDate || null } });
      setForm({ title: "", customerId: "", amount: "", expectedCloseDate: "" });
      void reload();
    } catch (err) {
      setActionError((err as Error).message);
    }
  };

  return (
    <section>
      <h1>Pipeline commercial</h1>
      <ErrorBanner message={error ?? actionError} />
      <div className="kanban">
        {STAGES.map((stage) => {
          const items = (data ?? []).filter((o) => o.stage === stage);
          return (
            <div key={stage} className="column">
              <h3>{STAGE_LABELS[stage]} <span className="muted">({items.length})</span></h3>
              {items.map((o) => (
                <div key={o.id} className="opp">
                  <strong>{o.title}</strong>
                  <span className="muted">{o.customerName}</span>
                  <span>{formatMoney(o.amount, o.currency)}</span>
                  <small className="muted">Clôture prévue : {formatDate(o.expectedCloseDate)}</small>
                  {!["WON", "LOST"].includes(o.stage) && (
                    <div className="actions">
                      {NEXT[o.stage] && <button className="small" onClick={() => move(o, NEXT[o.stage]!)}>→ {STAGE_LABELS[NEXT[o.stage]!]}</button>}
                      {(o.stage === "PROPOSAL" || o.stage === "NEGOTIATION") &&
                        <button className="small primary" onClick={() => move(o, "WON")}>Gagnée</button>}
                      <button className="small" onClick={() => move(o, "LOST")}>Perdue</button>
                    </div>
                  )}
                </div>
              ))}
            </div>
          );
        })}
      </div>
      <form className="card inline-form" onSubmit={create}>
        <h2>Nouvelle opportunité</h2>
        <input placeholder="Intitulé *" value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} required />
        <select value={form.customerId} onChange={(e) => setForm({ ...form, customerId: e.target.value })} required>
          <option value="">Client *</option>
          {customers.data?.content.map((c) => <option key={c.id} value={c.id}>{c.name}</option>)}
        </select>
        <input placeholder="Montant (TND) *" type="number" min="0" value={form.amount} onChange={(e) => setForm({ ...form, amount: e.target.value })} required />
        <input type="date" value={form.expectedCloseDate} onChange={(e) => setForm({ ...form, expectedCloseDate: e.target.value })} />
        <button className="primary">Créer</button>
      </form>
    </section>
  );
}
