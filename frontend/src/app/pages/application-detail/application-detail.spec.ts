import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { ChatDockService } from '../../core/chat/chat-dock.service';
import { I18nService } from '../../core/i18n/i18n.service';
import { ApplicationDetail, ApplicationStatus, StatusChange } from '../../shared/interfaces/application';
import { ApplicationService } from '../../shared/services/application.service';
import { ConversationService } from '../../shared/services/conversation.service';
import { ApplicationDetailPage, systemNote } from './application-detail';

const ANNA = { uuid: 'u-1', fullName: 'Anna R' };

function change(toStatus: ApplicationStatus, byUser = true): StatusChange {
  return { fromStatus: null, toStatus, changedBy: byUser ? ANNA : null, changedAt: '2027-01-10T09:00:00Z', comment: null };
}

describe('systemNote', () => {
  it('numbers the interview rounds in the order they were scheduled', () => {
    const history = [change('SUBMITTED'), change('INTERVIEW'), change('INTERVIEW')];

    expect(systemNote(history, 0)).toBeNull();
    expect(systemNote(history, 1)).toEqual({ key: 'application.roundScheduled', params: { number: 1 } });
    expect(systemNote(history, 2)).toEqual({ key: 'application.roundScheduled', params: { number: 2 } });
  });

  it('explains a rejection by the system, but not one by a recruiter', () => {
    const history = [change('SUBMITTED'), change('REJECTED', false)];

    expect(systemNote(history, 1)).toEqual({ key: 'application.positionFilled' });
    expect(systemNote([change('SUBMITTED'), change('REJECTED')], 1)).toBeNull();
  });
});

describe('ApplicationDetailPage', () => {
  it('shows a deleted candidate without name, email or CV', () => {
    const deleted: ApplicationDetail = {
      uuid: 'a-1', postingUuid: 'j-1', postingTitle: 'Backend Developer', postingStatus: 'OPEN',
      companyId: 7, companyName: 'Acme', candidate: { uuid: 'u-9', fullName: null }, candidateEmail: null,
      candidateGithub: null, candidateCity: null, candidateTechnologies: [], postingTechnologies: [],
      status: 'WITHDRAWN', coverLetter: null, cvFileName: null, cvSizeBytes: null,
      history: [{ fromStatus: 'SUBMITTED', toStatus: 'WITHDRAWN', changedBy: { uuid: 'u-9', fullName: null },
        changedAt: '2027-01-10T09:00:00Z', comment: null }],
      interviews: [], availableActions: [], submittedAt: '2027-01-09T09:00:00Z',
    };
    localStorage.clear();
    TestBed.configureTestingModule({
      imports: [ApplicationDetailPage],
      providers: [
        provideRouter([]),
        { provide: ApplicationService, useValue: { get: () => of(deleted) } },
        { provide: AuthService, useValue: { user: () => null, hasRole: () => true } },
      ],
    });
    TestBed.inject(I18nService).setLang('en');
    const fixture = TestBed.createComponent(ApplicationDetailPage);
    fixture.componentRef.setInput('uuid', 'a-1');
    fixture.detectChanges();
    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';

    expect(text).toContain('Deleted user');
    expect(text).toContain('by Deleted user');
    expect(text).toContain('Deleted with the account.');
    expect(text).not.toContain('Deleted user · ');
    expect(text).not.toContain('null');
    // Σε διαγραμμένο λογαριασμό δεν ξεκινά συνομιλία.
    expect((fixture.nativeElement as HTMLElement).textContent).not.toContain('Message');
  });

  it('lets a recruiter message the candidate, but not the candidate', () => {
    const application = {
      uuid: 'a-2', postingUuid: 'j-1', postingTitle: 'Backend Developer', postingStatus: 'OPEN',
      companyId: 7, companyName: 'Acme', candidate: { uuid: 'u-1', fullName: 'Stef GalAxis' },
      candidateEmail: 'stef@example.com', candidateGithub: null, candidateCity: null, candidateTechnologies: [],
      postingTechnologies: [], status: 'SUBMITTED', coverLetter: null, cvFileName: 'cv.pdf', cvSizeBytes: 100,
      history: [], interviews: [], availableActions: [], submittedAt: '2027-01-09T09:00:00Z',
    } as unknown as ApplicationDetail;
    const other = { uuid: 'u-9', fullName: 'Maria Candidate', avatar: null };
    const start = vi.fn(() => of({ uuid: 'c-1', other }));
    const open = vi.fn();
    const render = (role: string) => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({
        imports: [ApplicationDetailPage],
        providers: [
          provideRouter([]),
          { provide: ApplicationService, useValue: { get: () => of(application) } },
          { provide: ConversationService, useValue: { start } },
          { provide: ChatDockService, useValue: { open } },
          { provide: AuthService, useValue: { user: () => null, hasRole: (r: string) => r === role } },
        ],
      });
      TestBed.inject(I18nService).setLang('en');
      const fixture = TestBed.createComponent(ApplicationDetailPage);
      fixture.componentRef.setInput('uuid', 'a-2');
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    const button = (page: HTMLElement) =>
      Array.from(page.querySelectorAll('button')).find((b) => b.textContent?.trim().endsWith('Message'));

    expect(button(render('CANDIDATE'))).toBeUndefined();

    const page = render('RECRUITER');
    button(page)?.click();
    expect(start).toHaveBeenCalledWith('a-2');
    // η συνομιλία ανοίγει σε παράθυρο κάτω δεξιά
    expect(open).toHaveBeenCalledWith('c-1', other);
  });
});
