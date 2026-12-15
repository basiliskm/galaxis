import { AVATARS, avatarDataUrl, avatarSvg, defaultAvatar, profilePicture } from './avatars';

describe('avatars', () => {
  it('has 12 astronauts, each different', () => {
    expect(AVATARS).toHaveLength(12);
    expect(new Set(AVATARS.map((look) => look.id)).size).toBe(12);
    expect(new Set(AVATARS.map((look) => look.background + look.visor + look.detail)).size).toBe(12);
  });

  it('gives every account an astronaut of its own, the same each time', () => {
    const uuids = Array.from({ length: 60 }, (_, i) => crypto.randomUUID() + i);
    const looks = uuids.map(defaultAvatar);

    expect(uuids.map(defaultAvatar)).toEqual(looks);
    expect(new Set(looks.map((look) => look.id)).size).toBeGreaterThan(6);
  });

  it('shows the photo, and the astronaut only when there is none', () => {
    const uuid = 'b3a1c6e2-0000-4000-8000-000000000001';

    expect(profilePicture({ uuid, avatar: 'me.png' })).toMatch(/\/images\/me\.png$/);
    expect(profilePicture({ uuid, avatar: null })).toBe(avatarDataUrl(defaultAvatar(uuid)));
  });

  it('draws a whole SVG with the colours of the look', () => {
    const svg = avatarSvg(AVATARS[3]);
    const parsed = new DOMParser().parseFromString(svg, 'image/svg+xml');

    expect(parsed.querySelector('parsererror')).toBeNull();
    expect(svg).toContain(AVATARS[3].background);
    expect(svg).toContain(AVATARS[3].visor);
    expect(avatarDataUrl(AVATARS[3])).toMatch(/^data:image\/svg\+xml;charset=utf-8,%3Csvg/);
  });
});
