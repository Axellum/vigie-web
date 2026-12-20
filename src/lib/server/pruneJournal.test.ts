// deploy/vps/prune-journal.sh keeps the journal of the user vigie 14 days on a host whose journal belongs to the host: it
// deletes the archived files of that user once last written more than 14 days ago, and nothing else. Never the file
// journald writes to, nor the files of the system and of the other users.
import { execFileSync } from 'node:child_process';
import { mkdirSync, mkdtempSync, readdirSync, readFileSync, utimesSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';

const ROOT = join(import.meta.dirname, '..', '..', '..');
const SCRIPT = join(ROOT, 'deploy', 'vps', 'prune-journal.sh').replaceAll('\\', '/');
const DAY_S = 24 * 60 * 60;

/** A file of the fake journal, last written `days` days ago. */
function file(dir: string, name: string, days: number): void {
	const path = join(dir, name);
	writeFileSync(path, 'LPKSHHRH');
	const at = Date.now() / 1000 - days * DAY_S;
	utimesSync(path, at, at);
}

describe('prune-journal.sh', () => {
	it('deletes the archived files of the user last written more than 14 days ago, and nothing else', () => {
		const journal = mkdtempSync(join(tmpdir(), 'vigie-journal-'));
		const machine = join(journal, '0123456789abcdef0123456789abcdef');
		mkdirSync(machine);
		const gone = [
			'user-1002@aaaa-0000000000000001-0006600000000000.journal', // 30 days
			'user-1002@aaaa-0000000000000002-0006610000000000.journal', // 14 days and 2 hours
			'user-1002@aaaa-0000000000000003-0006620000000000.journal~' // set aside as damaged, 20 days
		];
		const kept = [
			'user-1002@aaaa-0000000000000004-0006630000000000.journal', // 13 days and 22 hours
			'user-1002@aaaa-0000000000000005-0006640000000000.journal', // 1 day
			'user-1002.journal', // the file journald writes to, however old
			'user-10021@bbbb-0000000000000001-0006600000000000.journal', // another user whose uid starts the same
			'user-1000@cccc-0000000000000001-0006600000000000.journal',
			'user-1001@dddd-0000000000000001-0006600000000000.journal',
			'system@eeee-0000000000000001-0006600000000000.journal',
			'system.journal'
		];
		file(machine, gone[0], 30);
		file(machine, gone[1], 14 + 2 / 24);
		file(machine, gone[2], 20);
		file(machine, kept[0], 14 - 2 / 24);
		file(machine, kept[1], 1);
		for (const name of kept.slice(2)) file(machine, name, 40);
		// Outside the folder of a machine, where journald never writes: left alone.
		file(journal, gone[0], 40);

		const said = execFileSync('bash', [SCRIPT, '1002', '14', journal.replaceAll('\\', '/')], {
			encoding: 'utf-8'
		});

		expect(readdirSync(machine).sort()).toEqual([...kept].sort());
		expect(readdirSync(journal).sort()).toEqual([gone[0], '0123456789abcdef0123456789abcdef'].sort());
		for (const name of gone) expect(said).toContain(name);
	});

	it('refuses a number of days that is not a whole number above 0', () => {
		const journal = mkdtempSync(join(tmpdir(), 'vigie-journal-'));
		for (const days of ['0', '-3', '14d', '1.5']) {
			expect(() =>
				execFileSync('bash', [SCRIPT, '1002', days, journal.replaceAll('\\', '/')], { stdio: 'pipe' })
			).toThrow();
		}
	});

	it('is set up on a managed host with settings of the journal that delete nothing of the host', () => {
		// The line of setup.sh that writes the drop-in of journald on a managed host, run into a file of its own.
		const setup = readFileSync(join(ROOT, 'deploy', 'vps', 'setup.sh'), 'utf-8');
		const managed = setup.slice(setup.indexOf('if [ "$managed" = 1 ]; then'), setup.indexOf('exit 0'));
		const lines = managed
			.split('\n')
			.filter((line) => line.includes('/etc/systemd/journald.conf.d/60-vigie.conf'));
		expect(lines).toHaveLength(1);
		const out = join(mkdtempSync(join(tmpdir(), 'vigie-journald-')), '60-vigie.conf').replaceAll('\\', '/');
		execFileSync('bash', ['-c', lines[0].trim().replace('/etc/systemd/journald.conf.d/60-vigie.conf', out)]);
		const settings = Object.fromEntries(
			readFileSync(out, 'utf-8')
				.split('\n')
				.filter((line) => line.includes('='))
				.map((line) => line.split('=') as [string, string])
		);
		expect(settings.MaxFileSec).toBe('1day');
		// journald keeps 100 files by default, all journals together: a file a day each must not delete the host's history.
		expect(Number(settings.SystemMaxFiles)).toBeGreaterThanOrEqual(1000);
		// Nothing that deletes the host's history by age or by size.
		for (const key of ['MaxRetentionSec', 'SystemMaxUse', 'SystemKeepFree', 'SystemMaxFileSize'])
			expect(settings).not.toHaveProperty(key);
		expect(managed).toContain('install -m 755 "$here/prune-journal.sh" /usr/local/sbin/vigie-prune-journal');
		expect(managed).toContain('systemctl enable -q --now vigie-prune-journal.timer');
	});
});
