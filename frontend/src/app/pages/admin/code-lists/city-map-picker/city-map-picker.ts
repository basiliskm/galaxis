import { Component, computed, input, output } from '@angular/core';

import { TranslatePipe } from '../../../../core/i18n/i18n.pipes';
import { GREECE_OUTLINE } from '../../../../shared/greece-map';
import { placeLabels } from '../../../home/career-map/career-map';

export interface MapMark {
  x: number;
  y: number;
  label: string;
}

export interface MapPosition {
  x: number;
  y: number;
}

const WIDTH = 400;
const HEIGHT = 340;
const STEP = 4;

@Component({
  selector: 'app-city-map-picker',
  imports: [TranslatePipe],
  templateUrl: './city-map-picker.html',
  styleUrl: './city-map-picker.css',
})
export class CityMapPicker {
  readonly marks = input<MapMark[]>([]);
  readonly position = input<MapPosition | null>(null);
  readonly label = input('');
  readonly placed = output<MapPosition>();
  protected readonly placedMarks = computed(() => placeLabels(this.marks(), WIDTH));

  protected readonly width = WIDTH;
  protected readonly height = HEIGHT;
  protected readonly greece = GREECE_OUTLINE;

  pick(event: MouseEvent): void {
    const box = (event.currentTarget as Element).getBoundingClientRect();
    if (!box.width || !box.height) {
      return;
    }
    this.emit(((event.clientX - box.left) / box.width) * WIDTH, ((event.clientY - box.top) / box.height) * HEIGHT);
  }

  nudge(event: KeyboardEvent): void {
    const moves: Record<string, [number, number]> = {
      ArrowLeft: [-STEP, 0],
      ArrowRight: [STEP, 0],
      ArrowUp: [0, -STEP],
      ArrowDown: [0, STEP],
    };
    const move = moves[event.key];
    if (!move) {
      return;
    }
    event.preventDefault();
    const from = this.position() ?? { x: WIDTH / 2, y: HEIGHT / 2 };
    this.emit(from.x + move[0], from.y + move[1]);
  }

  private emit(x: number, y: number): void {
    const clamp = (value: number, max: number) => Math.min(max, Math.max(0, Math.round(value)));
    this.placed.emit({ x: clamp(x, WIDTH), y: clamp(y, HEIGHT) });
  }
}
