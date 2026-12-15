// Οι συνομιλίες recruiter - υποψηφίου (docs/02 §28).

export interface ChatPerson {
  uuid: string;
  // κενό: ο λογαριασμός έχει διαγραφεί
  fullName: string | null;
  avatar: string | null;
}

export interface ChatCompany {
  id: number;
  name: string;
  logo: string | null;
}

export interface MessageFile {
  name: string;
  contentType: string;
  sizeBytes: number;
}

export interface ChatMessage {
  id: number;
  conversation: string;
  sender: string;
  mine: boolean;
  body: string | null;
  file: MessageFile | null;
  sentAt: string;
}

export interface Conversation {
  uuid: string;
  other: ChatPerson;
  company: ChatCompany;
  // true: ο χρήστης είναι ο recruiter της συνομιλίας
  recruiter: boolean;
  muted: boolean;
  unread: number;
  lastMessage: ChatMessage | null;
  lastMessageAt: string | null;
  // Μέχρι πότε διάβασε ο άλλος: το «Το είδε».
  otherReadAt: string | null;
}

export type ChatEventName = 'message' | 'read' | 'changed';

export interface ChatEvent {
  name: ChatEventName;
  conversation: string;
  message: ChatMessage | null;
  from: ChatPerson | null;
  muted: boolean | null;
  reader: string | null;
  readAt: string | null;
}

// Οι τύποι που δέχεται ο server· PDF και εικόνες ανοίγουν μέσα στην εφαρμογή.
export const ATTACHMENT_TYPES = [
  'application/pdf',
  'image/png',
  'image/jpeg',
  'image/webp',
  'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
];
export const ATTACHMENT_ACCEPT = '.pdf,.png,.jpg,.jpeg,.webp,.docx,.xlsx';
export const MAX_ATTACHMENT_BYTES = 5 * 1024 * 1024;
export const MAX_MESSAGE_LENGTH = 4000;

export function previewable(file: MessageFile): boolean {
  return file.contentType === 'application/pdf' || file.contentType.startsWith('image/');
}
