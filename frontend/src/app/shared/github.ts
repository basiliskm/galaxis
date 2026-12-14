import { AbstractControl, ValidationErrors } from '@angular/forms';

// Ο λογαριασμός GitHub του υποψηφίου (docs/02 §24). Ο server κρατά μόνο το username· εδώ δεχόμαστε
// και ό,τι συνήθως επικολλά κανείς: https://github.com/user, github.com/user/, @user.
export const GITHUB_MAX_LENGTH = 39;
const USERNAME = /^[A-Za-z0-9](?:-?[A-Za-z0-9])*$/;
const PROFILE_URL = /^(?:https?:\/\/)?(?:www\.)?github\.com\/([^/?#\s]+)\/?(?:[?#].*)?$/i;

export function toGithubUsername(text: string | null | undefined): string {
  const value = (text ?? '').trim();
  const fromUrl = PROFILE_URL.exec(value);
  return (fromUrl ? fromUrl[1] : value).replace(/^@/, '');
}

export function isGithubUsername(username: string): boolean {
  return username.length <= GITHUB_MAX_LENGTH && USERNAME.test(username);
}

export function githubUrl(username: string): string {
  return `https://github.com/${username}`;
}

// Κενό = κανένας λογαριασμός· αλλιώς ό,τι μένει μετά τη μετατροπή πρέπει να είναι username του GitHub.
export function githubUsername(control: AbstractControl<string | null>): ValidationErrors | null {
  const username = toGithubUsername(control.value);
  return username === '' || isGithubUsername(username) ? null : { github: true };
}

// Αυτό στέλνεται στον server: το καθαρό username, ή null.
export function githubValue(text: string | null | undefined): string | null {
  return toGithubUsername(text) || null;
}
