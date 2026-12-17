import { useState } from "react";
import { formatMoney } from "../api";
import { STAGE_LABELS, type StageStat } from "../types";

/**
 * Opportunités par étape : barres horizontales, une seule série (pas de légende, le titre la
 * nomme), valeur au bout de chaque barre, info-bulle au survol/focus (nombre + montant) et
 * vue tableau équivalente pour l'accessibilité.
 */
export function StageBarChart({ data, currency }: { data: StageStat[]; currency: string }) {
  const [hover, setHover] = useState<number | null>(null);
  const [asTable, setAsTable] = useState(false);
  const max = Math.max(1, ...data.map((d) => d.count));

  return (
    <figure className="chart">
      <figcaption>
        <span className="chart-title">Opportunités par étape</span>
        <button className="link small" onClick={() => setAsTable(!asTable)}>
          {asTable ? "Voir le graphique" : "Voir le tableau"}
        </button>
      </figcaption>
      {asTable ? (
        <table className="table">
          <thead><tr><th>Étape</th><th className="num">Opportunités</th><th className="num">Montant</th></tr></thead>
          <tbody>
            {data.map((d) => (
              <tr key={d.stage}><td>{STAGE_LABELS[d.stage]}</td><td className="num">{d.count}</td>
                <td className="num">{formatMoney(d.amount, currency)}</td></tr>
            ))}
          </tbody>
        </table>
      ) : (
        <div className="bars" role="list">
          {data.map((d, i) => (
            <div
              key={d.stage}
              className="bar-row"
              role="listitem"
              tabIndex={0}
              aria-label={`${STAGE_LABELS[d.stage]} : ${d.count} opportunités, ${formatMoney(d.amount, currency)}`}
              onMouseEnter={() => setHover(i)}
              onMouseLeave={() => setHover(null)}
              onFocus={() => setHover(i)}
              onBlur={() => setHover(null)}
            >
              <span className="bar-label">{STAGE_LABELS[d.stage]}</span>
              <span className="bar-track">
                <span className="bar" style={{ width: `${(d.count / max) * 100}%` }} />
                <span className="bar-value">{d.count}</span>
              </span>
              {hover === i && (
                <span className="tooltip" role="tooltip">
                  <strong>{STAGE_LABELS[d.stage]}</strong>
                  <span>{d.count} opportunité{d.count > 1 ? "s" : ""}</span>
                  <span>{formatMoney(d.amount, currency)}</span>
                </span>
              )}
            </div>
          ))}
        </div>
      )}
    </figure>
  );
}
