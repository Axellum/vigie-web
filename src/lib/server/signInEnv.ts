// The sign-in settings of this server, read once from the environment (docs/configuration.md): the sending of the codes
// by e-mail and Google. Each is off until it is configured, and the page then does not offer it.
import {
	VIGIE_GOOGLE_BASE_URL,
	VIGIE_GOOGLE_CLIENT_ID,
	VIGIE_GOOGLE_CLIENT_SECRET,
	VIGIE_MAIL_FROM,
	VIGIE_MAIL_OUTBOX,
	VIGIE_MAILS_PER_DAY,
	VIGIE_SMTP_URL
} from '$app/env/private';
import { DEFAULT_MAILS_PER_DAY } from './emailCodes';
import { googleConfig, type GoogleConfig } from './google';
import { outboxMailer, smtpMailer, type Mailer } from './mail';

let mailer: Mailer | null | undefined;
let google: GoogleConfig | null | undefined;

/** The way the codes are sent, or null when the codes by e-mail are off (no relay, or no sender address). */
export function codeMailer(): Mailer | null {
	if (mailer !== undefined) return mailer;
	const from = String(VIGIE_MAIL_FROM ?? '').trim();
	const outbox = String(VIGIE_MAIL_OUTBOX ?? '').trim();
	const smtp = String(VIGIE_SMTP_URL ?? '').trim();
	if (!from) {
		if (outbox || smtp) console.warn('[mail] VIGIE_MAIL_FROM is not set: the codes by e-mail are off');
		mailer = null;
	} else if (outbox) mailer = outboxMailer(outbox, from);
	else if (smtp) mailer = smtpMailer(smtp, from);
	else mailer = null;
	return mailer;
}

/** The e-mails the site sends in 24 hours at most, all addresses together. */
export function mailsPerDay(): number {
	const n = Number(VIGIE_MAILS_PER_DAY);
	return String(VIGIE_MAILS_PER_DAY ?? '').trim() !== '' && Number.isInteger(n) && n >= 0
		? n
		: DEFAULT_MAILS_PER_DAY;
}

/** Google's settings, or null when "Continue with Google" is off. */
export function googleSettings(): GoogleConfig | null {
	if (google === undefined)
		google = googleConfig({
			clientId: VIGIE_GOOGLE_CLIENT_ID,
			clientSecret: VIGIE_GOOGLE_CLIENT_SECRET,
			baseUrl: VIGIE_GOOGLE_BASE_URL
		});
	return google;
}
