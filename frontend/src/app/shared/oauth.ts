import { OAuthSignup } from './interfaces/user';

// Τι κρατά ο browser ανάμεσα στο κουμπί Google / GitHub και την επιστροφή (docs/02 §23). Σε
// sessionStorage: σβήνει με την καρτέλα, και ο γύρος στον πάροχο φορτώνει την εφαρμογή από την αρχή.
const SIGNUP_KEY = 'gx.oauthSignup';
const RETURN_KEY = 'gx.oauthReturn';
const EMPLOYER_KEY = 'gx.oauthEmployer';

export function keepSignup(signup: OAuthSignup): void {
  sessionStorage.setItem(SIGNUP_KEY, JSON.stringify(signup));
}

export function pendingSignup(): OAuthSignup | null {
  try {
    const signup = JSON.parse(sessionStorage.getItem(SIGNUP_KEY) ?? 'null') as OAuthSignup | null;
    return signup?.identityToken && signup.email ? signup : null;
  } catch {
    return null;
  }
}

export function forgetSignup(): void {
  sessionStorage.removeItem(SIGNUP_KEY);
}

export function keepReturnUrl(url: string | null): void {
  if (url) {
    sessionStorage.setItem(RETURN_KEY, url);
  } else {
    sessionStorage.removeItem(RETURN_KEY);
  }
}

// Ο εργοδότης πατά το κουμπί από την εγγραφή εργοδότη: χρειάζεται τη φόρμα της εταιρείας.
export function keepEmployer(employer: boolean): void {
  if (employer) {
    sessionStorage.setItem(EMPLOYER_KEY, 'true');
  } else {
    sessionStorage.removeItem(EMPLOYER_KEY);
  }
}

export function takeEmployer(): boolean {
  const employer = sessionStorage.getItem(EMPLOYER_KEY) === 'true';
  sessionStorage.removeItem(EMPLOYER_KEY);
  return employer;
}

// Μόνο διαδρομή μέσα στην εφαρμογή, όπως το returnUrl του login.
export function takeReturnUrl(): string {
  const url = sessionStorage.getItem(RETURN_KEY);
  sessionStorage.removeItem(RETURN_KEY);
  return url && url.startsWith('/') && !url.startsWith('//') ? url : '/';
}

export function providerName(provider: string): string {
  return provider === 'github' ? 'GitHub' : provider === 'google' ? 'Google' : provider;
}
