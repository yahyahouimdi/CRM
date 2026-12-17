import { formatMoney } from "../api";
import { ErrorBanner } from "../components/ErrorBanner";
import { StageBarChart } from "../components/StageBarChart";
import { StatTile } from "../components/StatTile";
import { useApi } from "../hooks";
import type { Dashboard } from "../types";

/** Tableau de bord commercial, alimenté par analytics-service (KPIs calculés à partir des événements). */
export function DashboardPage() {
  const { data, error, reload, loading } = useApi<Dashboard>("/analytics/dashboard");
  return (
    <section>
      <div className="page-head">
        <h1>Tableau de bord commercial</h1>
        <button onClick={reload} disabled={loading}>Actualiser</button>
      </div>
      <ErrorBanner message={error} />
      {data && (
        <>
          <div className="tiles">
            <StatTile label="Chiffre d'affaires gagné" value={formatMoney(data.wonRevenue, data.currency)}
                      hint={`${data.wonCount} opportunité${data.wonCount > 1 ? "s" : ""} gagnée${data.wonCount > 1 ? "s" : ""}`} />
            <StatTile label="Taux de conversion" value={`${Math.round(data.conversionRate * 100)} %`}
                      hint={`${data.wonCount} gagnées / ${data.wonCount + data.lostCount} closes`} />
            <StatTile label="Pipeline ouvert" value={formatMoney(data.openPipelineAmount, data.currency)} />
            <StatTile label="Clients" value={String(data.customersCount)} hint={`${data.leadsCount} leads`} />
          </div>
          <div className="grid-2">
            <StageBarChart data={data.opportunitiesByStage} currency={data.currency} />
            <div className="chart">
              <span className="chart-title">Activité par commercial</span>
              <table className="table">
                <thead>
                  <tr><th>Commercial</th><th className="num">Leads</th><th className="num">Ouvertes</th>
                    <th className="num">Gagnées</th><th className="num">CA gagné</th><th className="num">Échéances</th></tr>
                </thead>
                <tbody>
                  {data.activityByOwner.map((o) => (
                    <tr key={o.ownerId}>
                      <td>{o.ownerName}</td><td className="num">{o.leads}</td><td className="num">{o.openOpportunities}</td>
                      <td className="num">{o.opportunitiesWon}</td><td className="num">{formatMoney(o.wonAmount, data.currency)}</td>
                      <td className="num">{o.tasksDue}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          </div>
          <p className="muted small">
            Calculé le {new Date(data.generatedAt).toLocaleString("fr-FR")}{data.cached ? " (cache Redis)" : ""}
          </p>
        </>
      )}
    </section>
  );
}
