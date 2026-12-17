import { useState, type FormEvent } from "react";
import { useNavigate, useParams } from "react-router";
import { api, formatMoney } from "../api";
import { useAuth } from "../auth";
import { ErrorBanner } from "../components/ErrorBanner";
import { useApi } from "../hooks";
import { STAGE_LABELS, type Contact, type Customer, type Opportunity } from "../types";

export function CustomerDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const { hasRole } = useAuth();
  const customer = useApi<Customer>(`/customers/${id}`);
  const contacts = useApi<Contact[]>(`/customers/${id}/contacts`);
  const opportunities = useApi<Opportunity[]>(`/opportunities?customerId=${id}`);
  const [contact, setContact] = useState({ firstName: "", lastName: "", email: "", jobTitle: "" });
  const [error, setError] = useState<string | null>(null);

  const addContact = async (e: FormEvent) => {
    e.preventDefault();
    try {
      await api(`/customers/${id}/contacts`, { method: "POST", body: { ...contact, email: contact.email || null } });
      setContact({ firstName: "", lastName: "", email: "", jobTitle: "" });
      void contacts.reload();
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const erase = async () => {
    if (!confirm("Droit à l'oubli : supprimer ce client et purger ses données dans tous les services ?")) return;
    try {
      await api(`/customers/${id}/gdpr`, { method: "DELETE" });
      navigate("/customers");
    } catch (err) {
      setError((err as Error).message);
    }
  };

  const c = customer.data;
  return (
    <section>
      <ErrorBanner message={customer.error ?? error} />
      {c && (
        <>
          <div className="page-head">
            <h1>{c.name}</h1>
            {hasRole("MANAGER", "ADMIN") && <button className="danger" onClick={erase}>Droit à l'oubli (RGPD)</button>}
          </div>
          <p className="muted">{[c.industry, c.city, c.country].filter(Boolean).join(" · ")}</p>
          <div className="grid-2">
            <div className="card">
              <h2>Contacts</h2>
              <ul className="list">
                {contacts.data?.map((ct) => (
                  <li key={ct.id}><strong>{ct.firstName} {ct.lastName}</strong> {ct.jobTitle && <span className="muted">· {ct.jobTitle}</span>}
                    <br /><small className="muted">{ct.email} {ct.phone}</small></li>
                ))}
              </ul>
              <form className="inline-form" onSubmit={addContact}>
                <input placeholder="Prénom *" value={contact.firstName} onChange={(e) => setContact({ ...contact, firstName: e.target.value })} required />
                <input placeholder="Nom *" value={contact.lastName} onChange={(e) => setContact({ ...contact, lastName: e.target.value })} required />
                <input placeholder="E-mail" type="email" value={contact.email} onChange={(e) => setContact({ ...contact, email: e.target.value })} />
                <input placeholder="Fonction" value={contact.jobTitle} onChange={(e) => setContact({ ...contact, jobTitle: e.target.value })} />
                <button>Ajouter</button>
              </form>
            </div>
            <div className="card">
              <h2>Opportunités</h2>
              <ul className="list">
                {opportunities.data?.map((o) => (
                  <li key={o.id}>{o.title} <span className="muted">· {STAGE_LABELS[o.stage]} · {formatMoney(o.amount, o.currency)}</span></li>
                ))}
              </ul>
            </div>
          </div>
        </>
      )}
    </section>
  );
}
