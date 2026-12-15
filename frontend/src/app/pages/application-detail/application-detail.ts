import { DOCUMENT } from '@angular/common';
import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Observable } from 'rxjs';

import { AuthService } from '../../core/auth/auth.service';
import { ChatDockService } from '../../core/chat/chat-dock.service';
import { apiErrorMessage } from '../../core/http/api-error';
import { LocalDatePipe, TranslatePipe } from '../../core/i18n/i18n.pipes';
import { I18nService } from '../../core/i18n/i18n.service';
import { MessageKey } from '../../core/i18n/messages.en';
import { ApplicationAction, ApplicationDetail, StatusChange } from '../../shared/interfaces/application';
import { ApplicationService } from '../../shared/services/application.service';
import { ConversationService } from '../../shared/services/conversation.service';
import { CodeListValue } from '../../shared/interfaces/code-list';
import { matchingIds } from '../../shared/interfaces/technology';
import { TechnologyBadges } from '../../components/technology-badges/technology-badges';
import { Loader } from '../../components/loader/loader';
import { Busy } from '../../shared/busy';
import { githubUrl } from '../../shared/github';

const DESTRUCTIVE: ApplicationAction[] = ['REJECT', 'WITHDRAW', 'DECLINE_OFFER'];

export interface SystemNote {
  key: MessageKey;
  params?: Record<string, number>;
}

export function systemNote(history: StatusChange[], index: number): SystemNote | null {
  const change = history[index];
  if (change.toStatus === 'INTERVIEW') {
    const round = history.slice(0, index + 1).filter((entry) => entry.toStatus === 'INTERVIEW').length;
    return { key: 'application.roundScheduled', params: { number: round } };
  }
  if (change.toStatus === 'REJECTED' && !change.changedBy) {
    return { key: 'application.positionFilled' };
  }
  return null;
}

@Component({
  selector: 'app-application-detail',
  imports: [ReactiveFormsModule, RouterLink, TranslatePipe, LocalDatePipe, TechnologyBadges, Loader, Busy],
  templateUrl: './application-detail.html',
  styleUrl: './application-detail.css',
})
export class ApplicationDetailPage {
  private readonly applicationService = inject(ApplicationService);
  private readonly document = inject(DOCUMENT);
  protected readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nService);

  readonly uuid = input.required<string>();
  protected readonly systemNote = systemNote;

  readonly application = signal<ApplicationDetail | null>(null);
  // Όσες ζητά η αγγελία και ο υποψήφιος ξέρει στο επίπεδο που ζητά.
  readonly matches = computed(() => {
    const app = this.application();
    return app ? matchingIds(app.postingTechnologies, app.candidateTechnologies) : [];
  });
  private readonly error = signal<unknown>(null);
  readonly githubUrl = githubUrl;

  cityName(value: CodeListValue): string {
    return this.i18n.name(value);
  }

  readonly errorMessage = computed(() => (this.error() ? apiErrorMessage(this.error(), this.i18n) : null));

  readonly selected = signal<ApplicationAction | null>(null);
  readonly working = signal(false);
  readonly done = signal(false);
  private readonly actionError = signal<unknown>(null);
  readonly actionErrorMessage = computed(() =>
    this.actionError() ? apiErrorMessage(this.actionError(), this.i18n) : null,
  );

  private readonly fb = inject(FormBuilder).nonNullable;
  readonly commentForm = this.fb.group({ comment: ['', Validators.maxLength(1000)] });
  readonly interviewForm = this.fb.group({
    when: ['', Validators.required],
    location: ['', Validators.maxLength(255)],
    notes: ['', Validators.maxLength(2000)],
  });

  private readonly conversations = inject(ConversationService);
  private readonly dock = inject(ChatDockService);
  readonly startingChat = signal(false);
  private readonly chatError = signal<unknown>(null);
  readonly chatErrorMessage = computed(() => (this.chatError() ? apiErrorMessage(this.chatError(), this.i18n) : null));

  constructor() {
    effect(() => {
      const uuid = this.uuid();
      untracked(() => this.load(uuid));
    });
  }

  // Η συνομιλία με τον υποψήφιο: η υπάρχουσα, ή μια καινούργια.
  message(applicationUuid: string): void {
    this.startingChat.set(true);
    this.chatError.set(null);
    this.conversations.start(applicationUuid).subscribe({
      next: (conversation) => {
        this.startingChat.set(false);
        this.dock.open(conversation.uuid, conversation.other);
      },
      error: (error: unknown) => {
        this.startingChat.set(false);
        this.chatError.set(error);
      },
    });
  }

  isDestructive(action: ApplicationAction): boolean {
    return DESTRUCTIVE.includes(action);
  }

  choose(action: ApplicationAction): void {
    this.selected.set(action);
    this.done.set(false);
    this.actionError.set(null);
    this.commentForm.reset();
    this.interviewForm.reset();
    const comment = this.commentForm.controls.comment;
    comment.setValidators(action === 'REJECT' ? [Validators.required, Validators.maxLength(1000)] : Validators.maxLength(1000));
    comment.updateValueAndValidity();
  }

  cancel(): void {
    this.selected.set(null);
    this.actionError.set(null);
  }

  confirm(): void {
    const application = this.application();
    const action = this.selected();
    if (!application || !action) {
      return;
    }
    let request: Observable<ApplicationDetail>;
    if (action === 'SCHEDULE_INTERVIEW') {
      if (this.interviewForm.invalid) {
        this.interviewForm.markAllAsTouched();
        return;
      }
      const { when, location, notes } = this.interviewForm.getRawValue();
      request = this.applicationService.scheduleInterview(application.uuid, {
        scheduledAt: new Date(when).toISOString(),
        location: location.trim() || null,
        notes: notes.trim() || null,
      });
    } else {
      if (this.commentForm.invalid) {
        this.commentForm.markAllAsTouched();
        return;
      }
      request = this.applicationService.act(application.uuid, action, this.commentForm.getRawValue().comment);
    }

    this.working.set(true);
    this.actionError.set(null);
    request.subscribe({
      next: (updated) => {
        this.application.set(updated);
        this.selected.set(null);
        this.working.set(false);
        this.done.set(true);
      },
      error: (error: unknown) => {
        this.actionError.set(error);
        this.working.set(false);
      },
    });
  }

  downloadCv(): void {
    const application = this.application();
    if (!application) {
      return;
    }
    this.applicationService.downloadCv(application.uuid).subscribe({
      next: (blob) => {
        const url = URL.createObjectURL(blob);
        const link = this.document.createElement('a');
        link.href = url;
        link.download = application.cvFileName ?? 'cv.pdf';
        link.click();
        URL.revokeObjectURL(url);
      },
      error: (error: unknown) => this.actionError.set(error),
    });
  }

  private load(uuid: string): void {
    this.error.set(null);
    this.applicationService.get(uuid).subscribe({
      next: (application) => this.application.set(application),
      error: (error: unknown) => this.error.set(error),
    });
  }
}
