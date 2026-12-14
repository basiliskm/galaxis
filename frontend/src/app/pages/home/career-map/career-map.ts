import { Component, DestroyRef, ElementRef, afterNextRender, computed, inject, input, output, signal } from '@angular/core';

import { TranslatePipe } from '../../../core/i18n/i18n.pipes';
import { GREECE_OUTLINE } from '../../../shared/greece-map';
import { Place, REMOTE } from '../places';

export type Side = 'right' | 'left' | 'top' | 'bottom';

interface Point extends Place {
  x: number;
  y: number;
  side: Side;
  shift: number;
}

interface Box {
  left: number;
  top: number;
  right: number;
  bottom: number;
}

// Όλα σε pixels της οθόνης: οι ετικέτες έχουν σταθερό μέγεθος γραμμάτων, ενώ ο χάρτης μικραίνει
// με το πλάτος, οπότε μια ετικέτα «πιάνει» περισσότερο χάρτη σε στενή οθόνη.
const CHAR = 8.4; // μέσο πλάτος γράμματος στα 0.95rem
const LABEL_HEIGHT = 16;
const STAR = 10; // ακτίνα του αστεριού μαζί με τη λάμψη του
const GAP = 16; // από το κέντρο του αστεριού ως την αρχή της ετικέτας
const EDGE = 6;
const MAP_TITLE: Box = { left: 0, top: 0, right: 200, bottom: 34 };
const SIDES: Side[] = ['right', 'left', 'top', 'bottom'];

function labelBox(x: number, y: number, width: number, side: Side): Box {
  switch (side) {
    case 'right':
      return { left: x + GAP, right: x + GAP + width, top: y - LABEL_HEIGHT / 2, bottom: y + LABEL_HEIGHT / 2 };
    case 'left':
      return { left: x - GAP - width, right: x - GAP, top: y - LABEL_HEIGHT / 2, bottom: y + LABEL_HEIGHT / 2 };
    case 'top':
      return { left: x - width / 2, right: x + width / 2, top: y - STAR - 4 - LABEL_HEIGHT, bottom: y - STAR - 4 };
    case 'bottom':
      return { left: x - width / 2, right: x + width / 2, top: y + STAR + 4, bottom: y + STAR + 4 + LABEL_HEIGHT };
  }
}

function overlap(a: Box, b: Box): number {
  const width = Math.min(a.right, b.right) - Math.max(a.left, b.left);
  const height = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
  return width > 0 && height > 0 ? width * height : 0;
}

/**
 * Πού μπαίνει η ετικέτα κάθε πόλης: δεξιά αν χωρά, αλλιώς αριστερά, από πάνω ή από κάτω,
 * ώστε να μην πέφτει πάνω σε άλλο αστέρι ή άλλη ετικέτα και να μην κόβεται στην άκρη.
 * Από πάνω ή από κάτω η ετικέτα κεντράρεται στο αστέρι, και μετακινείται οριζόντια (`shift`, σε pixels)
 * όσο χρειάζεται για να μην κοπεί στην άκρη, π.χ. η Τηλεργασία στο αριστερό άκρο.
 * Αν δεν χωρά πουθενά, εκεί που σκεπάζει τα λιγότερα.
 * `mapWidth` είναι το πλάτος του χάρτη στην οθόνη, σε pixels.
 */
export function placeLabels<T extends { x: number; y: number; label: string }>(
  places: T[],
  mapWidth: number,
): (T & { side: Side; shift: number })[] {
  const scale = mapWidth / 400;
  const mapHeight = 340 * scale;
  const stars: Box[] = places.map((place) => ({
    left: place.x * scale - STAR,
    right: place.x * scale + STAR,
    top: place.y * scale - STAR,
    bottom: place.y * scale + STAR,
  }));
  const taken: Box[] = [MAP_TITLE];
  return places.map((place, index) => {
    const x = place.x * scale;
    const y = place.y * scale;
    const width = place.label.length * CHAR;
    let best: [number, Side, Box, number] = [Infinity, 'right', labelBox(x, y, width, 'right'), 0];
    for (const side of SIDES) {
      const box = labelBox(x, y, width, side);
      let shift = 0;
      if (side === 'top' || side === 'bottom') {
        shift = Math.max(0, EDGE - box.left) - Math.max(0, box.right - (mapWidth - EDGE));
        box.left += shift;
        box.right += shift;
      }
      const outside = box.left < EDGE || box.top < EDGE || box.right > mapWidth - EDGE || box.bottom > mapHeight - EDGE;
      const covered =
        (outside ? 1e6 : 0) +
        stars.reduce((sum, star, other) => sum + (other === index ? 0 : overlap(box, star)), 0) +
        taken.reduce((sum, other) => sum + overlap(box, other), 0);
      if (covered < best[0]) {
        best = [covered, side, box, Math.round(shift)];
      }
      if (covered === 0) {
        break;
      }
    }
    taken.push(best[2]);
    return { ...place, side: best[1], shift: best[3] };
  });
}

interface Star {
  x: number;
  y: number;
  r: number;
  opacity: number;
}

function starfield(count: number, seed: number): Star[] {
  let state = seed;
  const next = () => {
    state = (state * 1103515245 + 12345) % 2147483648;
    return state / 2147483648;
  };
  return Array.from({ length: count }, () => ({
    x: Math.round(6 + next() * 388),
    y: Math.round(6 + next() * 328),
    r: Math.round((0.5 + next() * 1.1) * 10) / 10,
    opacity: Math.round((0.25 + next() * 0.65) * 100) / 100,
  }));
}

function constellation(points: Point[]): [Point, Point][] {
  if (points.length < 2) {
    return [];
  }
  const joined = [points[0]];
  const rest = points.slice(1);
  const lines: [Point, Point][] = [];
  while (rest.length) {
    let best: [number, Point, number] = [Infinity, joined[0], 0];
    rest.forEach((point, index) => {
      for (const other of joined) {
        const distance = (point.x - other.x) ** 2 + (point.y - other.y) ** 2;
        if (distance < best[0]) {
          best = [distance, other, index];
        }
      }
    });
    const [point] = rest.splice(best[2], 1);
    lines.push([best[1], point]);
    joined.push(point);
  }
  return lines;
}

@Component({
  selector: 'app-career-map',
  imports: [TranslatePipe],
  templateUrl: './career-map.html',
  styleUrl: './career-map.css',
})
export class CareerMap {
  // Το πλάτος που είχε ο χάρτης στο mockup· διορθώνεται μόλις μετρηθεί ο πραγματικός.
  private readonly width = signal(510);

  constructor() {
    const host = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    const destroyRef = inject(DestroyRef);
    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') {
        return;
      }
      const observer = new ResizeObserver(() => {
        const width = host.getBoundingClientRect().width;
        if (width > 0) {
          this.width.set(Math.round(width));
        }
      });
      observer.observe(host);
      destroyRef.onDestroy(() => observer.disconnect());
    });
  }

  readonly places = input<Place[]>([]);
  readonly selected = input('');
  readonly picked = output<string>();

  protected readonly remote = REMOTE;
  protected readonly stars = starfield(48, 4417);
  protected readonly greece = GREECE_OUTLINE;
  protected readonly points = computed<Point[]>(() => {
    const placed = this.places().filter(
      (place): place is Place & { x: number; y: number } => typeof place.x === 'number' && typeof place.y === 'number',
    );
    return placeLabels(placed, this.width());
  });
  protected readonly lines = computed(() => constellation(this.points().filter((point) => point.id !== REMOTE)));
}
