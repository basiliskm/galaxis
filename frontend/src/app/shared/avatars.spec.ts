import { AVATARS, avatarDataUrl, avatarSvg, candidateAvatar, profilePicture } from './avatars';

describe('avatars', () => {
  it('has 12 astronauts, each different', () => {
    expect(AVATARS).toHaveLength(12);
    expect(new Set(AVATARS.map((look) => look.id)).size).toBe(12);
    expect(new Set(AVATARS.map((look) => look.background + look.visor + look.detail)).size).toBe(12);
  });

  it('gives every candidate an astronaut of their own, the same each time', () => {
    const uuids = Array.from({ length: 60 }, (_, i) => crypto.randomUUID() + i);
    const looks = uuids.map(candidateAvatar);

    expect(uuids.map(candidateAvatar)).toEqual(looks);
    expect(new Set(looks.map((look) => look.id)).size).toBeGreaterThan(6);
  });

  it('shows the astronaut for a candidate, even with an old photo, and the photo for the others', () => {
    const uuid = 'b3a1c6e2-0000-4000-8000-000000000001';

    expect(profilePicture({ uuid, type: 'CANDIDATE', avatar: 'old.png' })).toBe(avatarDataUrl(candidateAvatar(uuid)));
    expect(profilePicture({ uuid, type: 'RECRUITER', avatar: 'me.png' })).toMatch(/\/images\/me\.png$/);
    expect(profilePicture({ uuid, type: null, avatar: null })).toBeNull();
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
