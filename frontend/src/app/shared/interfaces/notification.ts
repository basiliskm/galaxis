// Οι ειδοποιήσεις του κέντρου ειδοποιήσεων (docs/02 §29). Το κείμενο το φτιάχνει η οθόνη, στη γλώσσα του χρήστη.
import { ChatCompany, ChatPerson } from './conversation';

export type NotificationType = 'NEW_APPLICATION' | 'APPLICATION_STATUS' | 'POSTING_FILLED';

export interface AppNotification {
  uuid: string;
  type: NotificationType;
  // η κατάσταση της αίτησης τη στιγμή της ειδοποίησης· κενό: η ειδοποίηση αφορά όλη την αγγελία
  status: string | null;
  postingUuid: string;
  postingTitle: string;
  company: ChatCompany;
  applicationUuid: string | null;
  // μόνο στις ειδοποιήσεις της εταιρείας
  candidate: ChatPerson | null;
  interviewAt: string | null;
  createdAt: string;
  read: boolean;
}

// Από το /api/events: νέα ειδοποίηση, ή «ξαναδιάβασε» (σύνδεση ή αλλαγή σε άλλη καρτέλα).
export type NotificationLive = { kind: 'new'; notification: AppNotification } | { kind: 'sync' };
