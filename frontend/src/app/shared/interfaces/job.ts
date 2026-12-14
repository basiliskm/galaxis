import { ApplicationStatus } from './application';
import { TechnologyPick, TechnologySkill } from './technology';
import { UserSummary } from './user';

export type WorkMode = 'ON_SITE' | 'HYBRID' | 'REMOTE';
export type EmploymentType = 'FULL_TIME' | 'PART_TIME' | 'INTERNSHIP';
export type ExperienceLevel = 'JUNIOR' | 'MID' | 'SENIOR' | 'LEAD';
export type JobStatus = 'DRAFT' | 'OPEN' | 'FILLED' | 'CLOSED';

export const WORK_MODES: WorkMode[] = ['ON_SITE', 'HYBRID', 'REMOTE'];
export const EMPLOYMENT_TYPES: EmploymentType[] = ['FULL_TIME', 'PART_TIME', 'INTERNSHIP'];
export const EXPERIENCE_LEVELS: ExperienceLevel[] = ['JUNIOR', 'MID', 'SENIOR', 'LEAD'];

// Οι ταξινομήσεις που δέχεται το backend (JobPostingService.SORTABLE)· η πρώτη είναι η προεπιλογή.
export const JOB_SORTS = { newest: 'createdAt,desc', salary: 'salaryMax,desc', deadline: 'applicationDeadline,asc' } as const;
export type JobSort = keyof typeof JOB_SORTS;

export interface Job {
  uuid: string;
  title: string;
  description: string;
  companyId: number;
  companyName: string;
  companyLogo: string | null;
  categoryId: number;
  categoryName: string;
  categoryNameEl: string | null;
  cityId: number | null;
  cityName: string | null;
  cityNameEl: string | null;
  workMode: WorkMode;
  employmentType: EmploymentType;
  experienceLevel: ExperienceLevel | null;
  salaryMin: number | null;
  salaryMax: number | null;
  openings: number;
  applicationDeadline: string | null;
  status: JobStatus;
  acceptingApplications: boolean;
  managedByYou: boolean;
  createdBy: UserSummary | null;
  createdAt: string;
  technologies: TechnologySkill[];
  myApplication: { uuid: string; status: ApplicationStatus } | null;
}

export interface JobFilters {
  q?: string;
  categoryId?: number[];
  technologyId?: number[];
  companyId?: number[];
  sectorId?: number[];
  workMode?: WorkMode[];
  employmentType?: EmploymentType[];
  experienceLevel?: ExperienceLevel[];
  cityId?: number;
  withSalary?: boolean;
  mine?: boolean;
}

export interface JobForm {
  title: string;
  description: string;
  categoryId: number;
  cityId: number | null;
  workMode: WorkMode;
  employmentType: EmploymentType;
  experienceLevel: ExperienceLevel;
  salaryMin: number | null;
  salaryMax: number | null;
  openings: number;
  applicationDeadline: string | null;
  technologies: TechnologyPick[];
}
