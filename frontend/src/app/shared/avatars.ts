import { User } from './interfaces/user';
import { imageUrl } from './images';

// Τα έτοιμα avatar: αστροναύτες, στο θέμα του «σύμπαντος», ζωγραφισμένοι εδώ σε SVG.
// - Ο υποψήφιος δεν διαλέγει: παίρνει έναν από το uuid του (candidateAvatar), πάντα τον ίδιο, και
//   δεν ανεβάζει φωτογραφία (ο server το αρνείται).
// - Οι υπόλοιποι μπορούν να διαλέξουν έναν· γίνεται PNG και ανεβαίνει από τον ίδιο δρόμο με μια
//   φωτογραφία (PUT /api/account/avatar).

export type SpaceDetail = 'star' | 'stars' | 'planet' | 'ringed' | 'moon' | 'comet' | 'antenna';

export interface AvatarLook {
  id: string;
  background: string;
  visor: string;
  accent: string;
  detail: SpaceDetail;
}

export const AVATARS: readonly AvatarLook[] = [
  { id: 'a01', background: '#cfe0ff', visor: '#1e2a4a', accent: '#3b5bdb', detail: 'star' },
  { id: 'a02', background: '#ffe2c7', visor: '#f08c00', accent: '#e8590c', detail: 'planet' },
  { id: 'a03', background: '#d3f5dc', visor: '#0c8599', accent: '#2b8a3e', detail: 'antenna' },
  { id: 'a04', background: '#e5dbff', visor: '#5f3dc4', accent: '#7048e8', detail: 'ringed' },
  { id: 'a05', background: '#ffd9e6', visor: '#a61e4d', accent: '#d6336c', detail: 'stars' },
  { id: 'a06', background: '#c9f2ee', visor: '#1864ab', accent: '#0c8599', detail: 'moon' },
  { id: 'a07', background: '#fff1c2', visor: '#343a40', accent: '#f59f00', detail: 'comet' },
  { id: 'a08', background: '#dde3ea', visor: '#212529', accent: '#495057', detail: 'antenna' },
  { id: 'a09', background: '#ffd8cc', visor: '#2b8a3e', accent: '#e03131', detail: 'star' },
  { id: 'a10', background: '#d0ebff', visor: '#862e9c', accent: '#1971c2', detail: 'ringed' },
  { id: 'a11', background: '#ebfbee', visor: '#e67700', accent: '#2f9e44', detail: 'planet' },
  { id: 'a12', background: '#f3d9fa', visor: '#0b7285', accent: '#ae3ec9', detail: 'moon' },
];

// Χρυσό για αστέρια, φεγγάρι και ουρά κομήτη: το λευκό χανόταν στα ανοιχτά φόντα.
const GOLD = '#f59f00';

// Η λεπτομέρεια γύρω από το κράνος: αστέρι, πλανήτης, φεγγάρι, κομήτης ή κεραία.
function detail(look: AvatarLook): string {
  const star = (x: number, y: number, r: number) =>
    `<path d="M${x} ${y - r}L${x + r * 0.3} ${y - r * 0.3}L${x + r} ${y}L${x + r * 0.3} ${y + r * 0.3}L${x} ${y + r}`
    + `L${x - r * 0.3} ${y + r * 0.3}L${x - r} ${y}L${x - r * 0.3} ${y - r * 0.3}Z" fill="${GOLD}"/>`;
  switch (look.detail) {
    case 'star':
      return star(51, 13, 5);
    case 'stars':
      return star(50, 11, 4) + star(13, 18, 3) + star(54, 26, 2.5);
    case 'planet':
      return `<circle cx="12" cy="15" r="6" fill="${look.accent}"/><circle cx="10" cy="13" r="1.5" fill="#fff" opacity=".5"/>`;
    case 'ringed':
      return `<circle cx="51" cy="46" r="7" fill="${look.accent}" opacity=".85"/>`
        + `<ellipse cx="51" cy="46" rx="11" ry="2.6" fill="none" stroke="${look.visor}" stroke-width="1.5"/>`;
    case 'moon':
      return `<circle cx="51" cy="14" r="7" fill="${GOLD}"/><circle cx="54" cy="12" r="6" fill="${look.background}"/>`;
    case 'comet':
      return `<path d="M44 18L58 6" stroke="${GOLD}" stroke-width="3" stroke-linecap="round" opacity=".6"/>`
        + `<circle cx="44" cy="18" r="3.5" fill="${look.accent}"/>`;
    case 'antenna':
      return `<line x1="32" y1="12" x2="32" y2="5" stroke="#adb5bd" stroke-width="2"/><circle cx="32" cy="5" r="2.5" fill="${look.accent}"/>`;
  }
}

/** Ο αστροναύτης του υποψηφίου: τυχαίος ανάμεσα στους 12, αλλά ο ίδιος σε κάθε σύνδεση. */
export function candidateAvatar(uuid: string): AvatarLook {
  let hash = 0;
  for (const char of uuid) {
    hash = (hash * 31 + char.charCodeAt(0)) >>> 0;
  }
  return AVATARS[hash % AVATARS.length];
}

/** Η εικόνα προφίλ όπως δείχνεται: ο αστροναύτης για τον υποψήφιο, αλλιώς η φωτογραφία του, ή null. */
export function profilePicture(user: Pick<User, 'uuid' | 'type' | 'avatar'>): string | null {
  return user.type === 'CANDIDATE' ? avatarDataUrl(candidateAvatar(user.uuid)) : imageUrl(user.avatar);
}

export function avatarSvg(look: AvatarLook): string {
  return [
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" width="256" height="256">`,
    `<rect width="64" height="64" fill="${look.background}"/>`,
    detail(look),
    // η στολή, με το σήμα στο στήθος
    `<path d="M12 64C14 50 22 46 32 46S50 50 52 64Z" fill="#f1f3f5"/>`,
    `<path d="M20 64C21 56 24 52 27 50" stroke="#dee2e6" stroke-width="1.5" fill="none"/>`,
    `<path d="M44 64C43 56 40 52 37 50" stroke="#dee2e6" stroke-width="1.5" fill="none"/>`,
    `<rect x="27" y="52" width="10" height="6" rx="2" fill="${look.accent}"/>`,
    // το κράνος και το σκούρο τζάμι με μια ανταύγεια
    `<circle cx="32" cy="28" r="16" fill="#f8f9fa" stroke="#ced4da" stroke-width="2"/>`,
    `<ellipse cx="32" cy="29" rx="11" ry="9" fill="${look.visor}"/>`,
    `<path d="M25 25Q28 22 32 22" stroke="#fff" stroke-width="2" fill="none" opacity=".7" stroke-linecap="round"/>`,
    `<circle cx="37.5" cy="33" r="1.2" fill="#fff" opacity=".5"/>`,
    `</svg>`,
  ].join('');
}

export function avatarDataUrl(look: AvatarLook): string {
  return 'data:image/svg+xml;charset=utf-8,' + encodeURIComponent(avatarSvg(look));
}

/** Το avatar ως PNG 256×256, έτοιμο για το ίδιο ανέβασμα με μια φωτογραφία. */
export function avatarPng(look: AvatarLook): Promise<File> {
  return new Promise((resolve, reject) => {
    const image = new Image();
    image.onload = () => {
      const canvas = document.createElement('canvas');
      canvas.width = canvas.height = 256;
      const context = canvas.getContext('2d');
      if (!context) {
        reject(new Error('No canvas'));
        return;
      }
      context.drawImage(image, 0, 0, 256, 256);
      canvas.toBlob(
        (blob) => (blob ? resolve(new File([blob], `avatar-${look.id}.png`, { type: 'image/png' })) : reject(new Error('No PNG'))),
        'image/png',
      );
    };
    image.onerror = () => reject(new Error('The avatar did not load'));
    image.src = avatarDataUrl(look);
  });
}
