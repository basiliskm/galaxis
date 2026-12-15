import { CodeListValue } from './code-list';
import { TechnologySkill } from './technology';
import { UserSummary } from './user';

export type ApplicationStatus =
  | 'SUBMITTED'
  | 'SCREENING'
  | 'INTERVIEW'
  | 'OFFERED'
  | 'HIRED'
  | 'REJECTED'
  | 'WITHDRAWN'
  | 'DECLINED';

export const APPLICATION_STATUSES: ApplicationStatus[] = [
  'SUBMITTED',
  'SCREENING',
  'INTERVIEW',
  'OFFERED',
  'HIRED',
  'REJECTED',
  'WITHDRAWN',
  'DECLINED',
];

export type ApplicationAction =
  | 'SCREEN'
  | 'SCHEDULE_INTERVIEW'
  | 'MAKE_OFFER'
  | 'REJECT'
  | 'ACCEPT_OFFER'
  | 'DECLINE_OFFER'
  | 'WITHDRAW';

export interface ApplicationSummary {
  uuid: string;
  postingUuid: string;
  postingTitle: string;
  companyName: string;
  candidate: UserSummary;
  status: ApplicationStatus;
  submittedAt: string;
  lastUpdate: string;
}

export interface StatusChange {
  fromStatus: ApplicationStatus | null;
  toStatus: ApplicationStatus;
  changedBy: UserSummary | null;
  changedAt: string;
  comment: string | null;
}

export interface Interview {
  roundNumber: number;
  scheduledAt: string;
  location: string | null;
  notes: string | null;
  scheduledBy: UserSummary | null;
}

export interface ApplicationDetail {
  uuid: string;
  postingUuid: string;
  postingTitle: string;
  postingStatus: string;
  companyId: number;
  companyName: string;
  candidate: UserSummary;
  candidateEmail: string | null;
  candidateGithub?: string | null;
  candidateCity: CodeListValue | null;
  candidateTechnologies: TechnologySkill[];
  postingTechnologies: TechnologySkill[];
  status: ApplicationStatus;
  coverLetter: string | null;
  // κενά: το βιογραφικό σβήστηκε μαζί με τον λογαριασμό
  cvFileName: string | null;
  cvSizeBytes: number | null;
  history: StatusChange[];
  interviews: Interview[];
  availableActions: ApplicationAction[];
  submittedAt: string;
}

export interface InterviewRequest {
  scheduledAt: string;
  location: string | null;
  notes: string | null;
}

export interface JobStats {
  postingUuid: string;
  postingStatus: string;
  openings: number;
  hired: number;
  openOffers: number;
  remainingOpenings: number;
  totalApplications: number;
  applicationsByStatus: Record<ApplicationStatus, number>;
}
