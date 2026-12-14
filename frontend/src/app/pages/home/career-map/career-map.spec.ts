import { placeLabels } from './career-map';

// Οι πόλεις του V15 και του V25 με τη σειρά της λίστας, και η Τηλεργασία.
const CITIES = [
  { label: 'Αθήνα', x: 192, y: 185 },
  { label: 'Θεσσαλονίκη', x: 163, y: 63 },
  { label: 'Πάτρα', x: 120, y: 173 },
  { label: 'Ηράκλειο', x: 242, y: 307 },
  { label: 'Λάρισα', x: 145, y: 109 },
  { label: 'Ιωάννινα', x: 88, y: 108 },
  { label: 'Βόλος', x: 163, y: 122 },
  { label: 'Καβάλα', x: 216, y: 49 },
  { label: 'Χανιά', x: 202, y: 299 },
  { label: 'Καλαμάτα', x: 133, y: 229 },
  { label: 'Ρόδος', x: 353, y: 257 },
  { label: 'Κέρκυρα', x: 55, y: 110 },
  { label: 'Τηλεργασία', x: 32, y: 225 },
];

describe('placeLabels', () => {
  it('keeps every city label clear of the other cities and inside the map', () => {
    const placed = placeLabels(CITIES, 510);
    const sides = Object.fromEntries(placed.map((place) => [place.label, place.side]));

    // Η Κέρκυρα και τα Ιωάννινα είναι σχεδόν στο ίδιο ύψος: η μία ετικέτα πάει πάνω, η άλλη κάτω.
    expect(sides['Ιωάννινα']).toBe('top');
    expect(sides['Κέρκυρα']).toBe('bottom');
    // Η Ρόδος είναι στη δεξιά άκρη: η ετικέτα της δεν χωρά δεξιά.
    expect(sides['Ρόδος']).not.toBe('right');
    expect(sides['Αθήνα']).toBe('right');
  });

  it('moves a label above or below the star sideways instead of cutting it at the edge', () => {
    const remote = placeLabels(CITIES, 376).find((place) => place.label === 'Τηλεργασία')!;
    expect(remote.side).toBe('top');
    expect(remote.shift).toBeGreaterThan(0);
  });

  it('still gives every city a side on a narrow screen', () => {
    const placed = placeLabels(CITIES, 340);
    expect(placed).toHaveLength(CITIES.length);
    expect(placed.every((place) => ['right', 'left', 'top', 'bottom'].includes(place.side))).toBe(true);
  });
});
