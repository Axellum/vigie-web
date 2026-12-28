// Sending the site's e-mails: today only the codes to sign in. Through any SMTP service (the address of its relay and the
// account in VIGIE_SMTP_URL), or into a folder for the tests (VIGIE_MAIL_OUTBOX: one JSON file a message, nothing sent).
// Nothing here reads the environment: src/lib/server/mailEnv.ts does, so that tests can give a configuration of their own.
import { randomUUID } from 'node:crypto';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import nodemailer from 'nodemailer';
import { inLang, type Lang } from '#lib/i18n.js';

export interface MailMessage {
	to: string;
	subject: string;
	text: string;
}

export interface Mailer {
	send(message: MailMessage): Promise<void>;
}

/** A relay reached by SMTP: smtp://… (STARTTLS required) or smtps://… (TLS from the start), with its account in the URL. */
export function smtpMailer(url: string, from: string): Mailer {
	const transport = nodemailer.createTransport({
		url,
		requireTLS: url.startsWith('smtp://'),
		connectionTimeout: 10_000,
		greetingTimeout: 10_000,
		socketTimeout: 20_000
	});
	return {
		async send(message) {
			await transport.sendMail({ from, ...message });
		}
	};
}

/**
 * Why a message did not leave, in codes only, for the journal: the kind of failure, which wait ran out, the command and the
 * relay's reply codes (`EENVELOPE, RCPT TO, 550 5.1.1`). Never the words of the error: a relay often repeats in them the
 * address it refuses.
 */
export function mailFailure(e: unknown): string {
	if (!(e instanceof Error)) return 'unknown error';
	const { code, originalCode, timeoutType, command, responseCode, response } = e as Error &
		Record<string, unknown>;
	const enhanced =
		typeof response === 'string' ? /^\d{3}[ -]([245]\.\d{1,3}\.\d{1,3})(?=\s|$)/.exec(response)?.[1] : null;
	// A reply code has three digits: a relay that breaks the protocol does not get to write anything else here.
	const reply = Number(responseCode) >= 100 && Number(responseCode) <= 599 ? Number(responseCode) : null;
	const word = (v: unknown) => (typeof v === 'string' && /^[A-Z][A-Z0-9_ -]{0,59}$/.test(v) ? v : null);
	const codes = [word(code), word(originalCode), word(timeoutType), word(command)];
	return [...codes, [reply, enhanced].filter(Boolean).join(' ')].filter(Boolean).join(', ') || e.name;
}

/** The messages written to a folder, for the tests: nothing leaves the machine. */
export function outboxMailer(dir: string, from: string): Mailer {
	return {
		async send(message) {
			mkdirSync(dir, { recursive: true });
			const at = new Date().toISOString();
			writeFileSync(
				join(dir, `${at.replace(/[:.]/g, '-')}-${randomUUID()}.json`),
				JSON.stringify({ from, at, ...message })
			);
		}
	};
}

/** A code as it is read in a message: two groups of three digits. */
export const spacedCode = (code: string): string => `${code.slice(0, 3)} ${code.slice(3)}`;

const CODE_MAIL = {
	fr: {
		subject: '{code} est votre code Vigie',
		code: 'Votre code pour vous connecter à Vigie : {code}',
		once: 'Il fonctionne {minutes} minutes, une fois, et seulement sur {host}. Ne le donnez à personne : Vigie ne vous le demandera jamais.',
		ignore: 'Vous n’avez rien demandé ? Ignorez ce message : sans le code, personne ne peut se connecter.'
	},
	en: {
		subject: '{code} is your Vigie code',
		code: 'Your code to sign in to Vigie: {code}',
		once: 'It works for {minutes} minutes, once, and only on {host}. Never give it to anyone: Vigie never asks for it.',
		ignore: 'You did not ask for it? Ignore this message: without the code, nobody can sign in.'
	}
};

/** The message that carries a code, in the person's language. `host` is the site's own name, so that a code asked for on
 *  another site that imitates this one is not given away. */
export function codeMessage(
	lang: Lang,
	code: string,
	host: string,
	minutes: number
): Omit<MailMessage, 'to'> {
	const words = inLang(lang, CODE_MAIL);
	const filled = (text: string) =>
		text.replace(/\{(\w+)\}/g, (whole, name: string) => {
			const value = { code: spacedCode(code), host, minutes: String(minutes) }[name];
			return value ?? whole;
		});
	return {
		subject: filled(words.subject),
		text: [words.code, words.once, words.ignore, `Vigie · https://${host}`].map(filled).join('\n\n')
	};
}
