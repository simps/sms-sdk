export interface Config {
  spId: string;
  password: string;
  baseUrl?: string;
  timeoutMs?: number;
  gatewayAuth?: (method: 'GET' | 'POST', target: string, body: string) =>
    Record<string, string> | Promise<Record<string, string>>;
}

export interface Success {
  code: 0 | '0';
  msg: string;
}
export interface SendResult extends Success {
  msg_id: string;
}
export interface BatchResult extends SendResult {
  failed_data: Record<string, string>;
}
export interface Report {
  ext: string;
  msg_id: string;
  mobile: string;
  status: string;
  time: string;
  price: string;
}
export interface Reply {
  content: string;
  mobile: string;
  msg_id: string;
  reply_id?: string;
  ext: string;
  time: string;
}
export function parseReports(text: string): Report[];
export function parseReplies(text: string): Reply[];
export interface PullResult<T> extends Success {
  data: string;
  hash?: string;
  records: T[];
}
export interface BalanceResult extends Success {
  data: { balance: string; num?: string };
}
export class SmsError extends Error {
  readonly kind: 'validation' | 'auth' | 'transport' | 'http' | 'protocol' | 'business' | 'batch';
  readonly status: number;
  readonly code?: number | string;
  readonly response: (Record<string, unknown> & {
    msg_id?: string; failed_data?: Record<string, string>;
  }) | null;
  readonly body: string;
}
export class Client {
  constructor(config: Config);
  sendSingle(mobile: string, content: string, options?: {
    ext?: string; uuid?: string; replyId?: string;
  }): Promise<SendResult>;
  sendBatch(mobiles: readonly string[], content: string, options?: { ext?: string }): Promise<BatchResult>;
  getReports(): Promise<PullResult<Report>>;
  getReplies(): Promise<PullResult<Reply>>;
  getBalance(): Promise<BalanceResult>;
}
