import { Routes } from '@angular/router';

import { authGuard, guestGuard, publishGuard, roleGuard } from './core/auth/auth.guards';
import { Home } from './pages/home/home';

export const routes: Routes = [
  { path: '', component: Home },
  {
    path: 'login',
    canActivate: [guestGuard],
    loadComponent: () => import('./pages/login/login').then((m) => m.Login),
  },
  {
    path: 'oauth',
    canActivate: [guestGuard],
    loadComponent: () => import('./pages/oauth/oauth').then((m) => m.OAuthLanding),
  },
  {
    path: 'forgot-password',
    canActivate: [guestGuard],
    loadComponent: () => import('./pages/forgot-password/forgot-password').then((m) => m.ForgotPassword),
  },
  {
    path: 'register',
    canActivate: [guestGuard],
    loadComponent: () => import('./pages/register/register').then((m) => m.Register),
  },
  {
    path: 'jobs',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/job-list/job-list').then((m) => m.JobList),
  },
  {
    // Πριν από το jobs/:uuid, αλλιώς το «new» θα διαβαζόταν ως uuid.
    path: 'jobs/new',
    canActivate: [roleGuard('RECRUITER'), publishGuard],
    loadComponent: () => import('./pages/job-form/job-form').then((m) => m.JobFormPage),
  },
  {
    path: 'jobs/:uuid/edit',
    canActivate: [roleGuard('RECRUITER')],
    loadComponent: () => import('./pages/job-form/job-form').then((m) => m.JobFormPage),
  },
  {
    path: 'jobs/:uuid',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/job-detail/job-detail').then((m) => m.JobDetail),
  },
  {
    path: 'applications/mine',
    canActivate: [roleGuard('CANDIDATE')],
    loadComponent: () => import('./pages/my-applications/my-applications').then((m) => m.MyApplications),
  },
  {
    // Ο ADMIN δεν βλέπει αιτήσεις.
    path: 'applications/:uuid',
    canActivate: [roleGuard('CANDIDATE', 'RECRUITER')],
    loadComponent: () =>
      import('./pages/application-detail/application-detail').then((m) => m.ApplicationDetailPage),
  },
  {
    // Οι συνομιλίες recruiter - υποψηφίου.
    path: 'messages',
    canActivate: [roleGuard('CANDIDATE', 'RECRUITER')],
    loadComponent: () => import('./pages/messages/messages').then((m) => m.MessagesPage),
  },
  {
    path: 'messages/:uuid',
    canActivate: [roleGuard('CANDIDATE', 'RECRUITER')],
    loadComponent: () => import('./pages/messages/messages').then((m) => m.MessagesPage),
  },
  {
    // Το κέντρο ειδοποιήσεων: όλες, με σελίδες (docs/02 §29).
    path: 'notifications',
    canActivate: [roleGuard('CANDIDATE', 'RECRUITER')],
    loadComponent: () => import('./pages/notifications/notifications').then((m) => m.NotificationsPage),
  },
  {
    path: 'companies/:id',
    loadComponent: () => import('./pages/company/company').then((m) => m.CompanyPage),
  },
  {
    path: 'account',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/account/account').then((m) => m.AccountPage),
  },
  {
    path: 'companies/:id/edit',
    canActivate: [authGuard],
    loadComponent: () => import('./pages/company-form/company-form').then((m) => m.CompanyFormPage),
  },
  {
    // Για όλους, και χωρίς σύνδεση.
    path: 'salary',
    loadComponent: () => import('./pages/salary/salary').then((m) => m.SalaryPage),
  },
  {
    path: 'admin',
    canActivate: [roleGuard('ADMIN')],
    loadComponent: () => import('./pages/admin/admin').then((m) => m.AdminPage),
  },
  { path: '**', redirectTo: '' },
];
