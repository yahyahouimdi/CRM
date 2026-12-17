import { fireEvent, render, screen } from "@testing-library/react";
import { StageBarChart } from "../components/StageBarChart";
import type { StageStat } from "../types";

const data: StageStat[] = [
  { stage: "NEW", count: 2, amount: 1000 },
  { stage: "WON", count: 4, amount: 72800 },
];

describe("StageBarChart", () => {
  it("dessine une barre par étape, proportionnelle au maximum, avec la valeur au bout", () => {
    const { container } = render(<StageBarChart data={data} currency="TND" />);
    const bars = container.querySelectorAll<HTMLElement>(".bar");
    expect(bars).toHaveLength(2);
    expect(bars[0].style.width).toBe("50%");
    expect(bars[1].style.width).toBe("100%");
    expect(screen.getByText("Gagné")).toBeInTheDocument();
  });

  it("affiche une info-bulle au survol et propose une vue tableau", () => {
    render(<StageBarChart data={data} currency="TND" />);
    fireEvent.mouseEnter(screen.getAllByRole("listitem")[1]);
    expect(screen.getByRole("tooltip")).toHaveTextContent("4 opportunités");

    fireEvent.click(screen.getByText("Voir le tableau"));
    expect(screen.getByRole("table")).toBeInTheDocument();
  });
});
