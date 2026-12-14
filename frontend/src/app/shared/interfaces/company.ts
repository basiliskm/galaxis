import { CodeListValue } from './code-list';
import { EmploymentType, WorkMode } from './job';

// Ίδιο σχήμα με το CompanyReadOnlyDTO του backend· cityIds = η έδρα και τα γραφεία.
export interface Company {
  id: number;
  name: string;
  description: string | null;
  website: string | null;
  cityIds: number[];
  logo: string | null;
}

export interface CompanyJob {
  uuid: string;
  title: string;
  cityName: string | null;
  cityNameEl: string | null;
  workMode: WorkMode;
  employmentType: EmploymentType;
}

export interface CompanyProfile {
  id: number;
  name: string;
  description: string | null;
  mission: string | null;
  website: string | null;
  email: string | null;
  phone: string | null;
  address: string | null;
  vatNumber: string | null;
  logo: string | null;
  city: CodeListValue | null;
  size: CodeListValue | null;
  sectors: CodeListValue[];
  offices: CodeListValue[];
  technologies: CodeListValue[];
  editable: boolean;
  manageRecruiters: boolean;
  openJobs: CompanyJob[];
}

export interface CompanyRecruiter {
  uuid: string;
  firstname: string;
  lastname: string;
  email: string;
  registered: string;
  hr: boolean;
  active: boolean;
}

export interface CompanyRecruiterRequest {
  username: string;
  email: string;
  password: string;
  firstname: string;
  lastname: string;
}

export interface CompanyUpdate {
  name: string;
  vatNumber: string | null;
  description: string | null;
  mission: string | null;
  website: string | null;
  email: string | null;
  phone: string | null;
  address: string | null;
  cityId: number | null;
  sizeId: number | null;
  sectorIds: number[];
  officeCityIds: number[];
  technologyIds: number[];
}
