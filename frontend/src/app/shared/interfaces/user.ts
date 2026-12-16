import { TechnologyPick, TechnologySkill } from './technology';

export type Role = 'CANDIDATE' | 'RECRUITER' | 'ADMIN';

export type UserType = Exclude<Role, 'ADMIN'>;

export interface User {
  uuid: string;
  username: string;
  email: string;
  firstname: string;
  lastname: string;
  type: UserType | null;
  admin: boolean;
  active: boolean;
  employmentStatus?: string | null;
  jobCategories?: string[];
  birthDate?: string | null;
  city?: string | null;
  technologies?: TechnologySkill[];
  company?: UserCompany | null;
  avatar?: string | null;
  // Το βιογραφικό του λογαριασμού (μόνο υποψήφιοι)· το προτείνει η αίτηση.
  cvFileName?: string | null;
  cvSizeBytes?: number | null;
  // Μόνο υποψήφιοι: https://github.com/<githubUsername>.
  githubUsername?: string | null;
  // false: λογαριασμός από Google / GitHub χωρίς κωδικό· ο πρώτος ορίζεται χωρίς τον τωρινό.
  hasPassword?: boolean;
  // Email για νέες αιτήσεις, αλλαγές κατάστασης και νέα μηνύματα (V34).
  emailNotifications?: boolean;
}

export interface AccountPreferences {
  language?: 'el' | 'en';
  emailNotifications?: boolean;
}

export interface AccountUpdate {
  firstname: string;
  lastname: string;
  employmentStatusId: number | null;
  jobCategoryIds: number[];
  birthDate: string | null;
  cityId: number | null;
  technologies: TechnologyPick[];
  githubUsername: string | null;
}

export interface UserCompany {
  id: number;
  name: string;
  // Head of HR: φτιάχνει recruiters της εταιρείας.
  hr: boolean;
}

export interface UserSummary {
  uuid: string;
  // κενό: ο λογαριασμός έχει διαγραφεί
  fullName: string | null;
}

export interface AuthResponse {
  token: string;
  expiresIn: number;
  user: User;
}

export interface SignupRequest {
  username: string;
  email: string;
  firstname: string;
  lastname: string;
  employmentStatusId: number | null;
  jobCategoryIds: number[];
  birthDate: string | null;
  cityId: number | null;
  technologies: TechnologyPick[];
  githubUsername?: string | null;
  language: 'el' | 'en';
}

// Το email αποδεικνύεται με τον κωδικό του email (verificationToken) ή με Google / GitHub (identityToken)·
// με τον πάροχο ο κωδικός πρόσβασης λείπει.
export interface EmailProof {
  password?: string;
  confirmPassword?: string;
  verificationToken?: string;
  identityToken?: string;
}

export interface RegisterRequest extends SignupRequest, EmailProof {}

export interface EmployerSignupRequest {
  username: string;
  email: string;
  firstname: string;
  lastname: string;
  companyName: string;
  vatNumber: string;
  cityId: number;
  website: string;
  language: 'el' | 'en';
}

export interface EmployerRegisterRequest extends EmployerSignupRequest, EmailProof {}

export type OAuthProvider = 'google' | 'github';

// Νέο email από Google / GitHub: τα στοιχεία της εγγραφής (το όνομα μπορεί να λείπει).
export interface OAuthSignup {
  identityToken: string;
  provider: OAuthProvider;
  email: string;
  firstname?: string | null;
  lastname?: string | null;
  // Μόνο μέσω GitHub: προτείνεται για το πεδίο GitHub της φόρμας.
  githubUsername?: string | null;
}

// Ένα από τα δύο: login (γνωστός χρήστης) ή signup (νέος).
export interface OAuthResult {
  login?: AuthResponse | null;
  signup?: OAuthSignup | null;
}

export interface VerificationStarted {
  verificationId: string;
  expiresAt: string;
  resendAfterSeconds: number;
}
