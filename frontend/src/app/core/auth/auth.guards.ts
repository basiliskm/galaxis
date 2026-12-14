import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';

import { Role } from '../../shared/interfaces/user';
import { AuthService } from './auth.service';

export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  return auth.loggedIn() || inject(Router).createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
};

export function roleGuard(...roles: Role[]): CanActivateFn {
  return (_route, state) => {
    const auth = inject(AuthService);
    const router = inject(Router);
    if (!auth.loggedIn()) {
      return router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
    }
    return auth.hasRole(...roles) || router.createUrlTree(['/jobs']);
  };
}

// Νέα αγγελία μόνο όταν έχουν εγκριθεί η εταιρεία και η ένταξη του εργοδότη.
export const publishGuard: CanActivateFn = () => {
  return inject(AuthService).canPublish() || inject(Router).createUrlTree(['/jobs']);
};

export const guestGuard: CanActivateFn = () => {
  return !inject(AuthService).loggedIn() || inject(Router).createUrlTree(['/']);
};
