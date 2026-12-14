import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';

import { Role } from '../../shared/interfaces/user';
import { authGuard, guestGuard, publishGuard, roleGuard } from './auth.guards';
import { AuthService } from './auth.service';

describe('route guards', () => {
  function setUp(role: Role | null, canPublish = true): void {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: {
            loggedIn: () => role !== null,
            hasRole: (...roles: Role[]) => role !== null && roles.includes(role),
            canPublish: () => canPublish,
          },
        },
      ],
    });
  }

  function run(guard: typeof authGuard, url = '/applications/mine'): boolean | UrlTree {
    return TestBed.runInInjectionContext(() =>
      guard({} as ActivatedRouteSnapshot, { url } as RouterStateSnapshot),
    ) as boolean | UrlTree;
  }

  function serialize(result: boolean | UrlTree): string | boolean {
    return result instanceof UrlTree ? TestBed.inject(Router).serializeUrl(result) : result;
  }

  it('sends a visitor to the login page and back here afterwards', () => {
    setUp(null);

    expect(serialize(run(authGuard))).toBe('/login?returnUrl=%2Fapplications%2Fmine');
  });

  it('lets a logged-in user through', () => {
    setUp('RECRUITER');

    expect(run(authGuard)).toBe(true);
  });

  it('sends the wrong role to the catalogue', () => {
    setUp('RECRUITER');

    expect(serialize(run(roleGuard('CANDIDATE')))).toBe('/jobs');
  });

  it('opens a new job only to an employer of a company', () => {
    setUp('RECRUITER', false);
    expect(serialize(run(publishGuard, '/jobs/new'))).toBe('/jobs');

    setUp('RECRUITER', true);
    expect(run(publishGuard, '/jobs/new')).toBe(true);
  });

  it('lets the right role through', () => {
    setUp('CANDIDATE');

    expect(run(roleGuard('CANDIDATE', 'RECRUITER'))).toBe(true);
  });

  it('keeps logged-in users away from login and register', () => {
    setUp('CANDIDATE');
    expect(serialize(run(guestGuard, '/login'))).toBe('/');

    setUp(null);
    expect(run(guestGuard, '/login')).toBe(true);
  });
});
