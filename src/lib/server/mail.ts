// Sending the site's e-mails: today only the codes to sign in. Through any SMTP service (the address of its relay and the
// account in VIGIE_SMTP_URL), or into a folder for the tests (VIGIE_MAIL_OUTBOX: one JSON file a message, nothing sent).
// Nothing here reads the environment: src/lib/server/mailEnv.ts does, so that tests can give a configuration of their own.
import { randomUUID } from 'node:crypto';
import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import nodemailer from 'nodemailer';
import type { Lang } from '#lib/i18n.js';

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

/** The message that carries a code, in the person's language. `host` is the site's own name, so that a code asked for on
 *  another site that imitates this one is not given away. */
export function codeMessage(
	lang: Lang,
	code: string,
	host: string,
	minutes: number
): Omit<MailMessage, 'to'> {
	const shown = spacedCode(code);
	if (lang === 'en')
		return {
			subject: `${shown} is your Vigie code`,
			text: [
				`Your code to sign in to Vigie: ${shown}`,
				'',
				`It works for ${minutes} minutes, once, and only on ${host}. Never give it to anyone: Vigie never asks for it.`,
				'',
				'You did not ask for it? Ignore this message: without the code, nobody can sign in.',
				'',
				`Vigie · https://${host}`
			].join('\n')
		};
	return {
		subject: `${shown} est votre code Vigie`,
		text: [
			`Votre code pour vous connecter à Vigie : ${shown}`,
			'',
			`Il fonctionne ${minutes} minutes, une fois, et seulement sur ${host}. Ne le donnez à personne : Vigie ne vous le demandera jamais.`,
			'',
			'Vous n’avez rien demandé ? Ignorez ce message : sans le code, personne ne peut se connecter.',
			'',
			`Vigie · https://${host}`
		].join('\n')
	};
}
