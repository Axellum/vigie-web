// Corrects the PostgreSQL driver (`postgres` 3.4.11) in node_modules, after every `npm ci` (`postinstall` in package.json).
//
// As published, when the connection is lost in the middle of a transaction, the driver goes on writing the transaction's
// next statement, or its rollback, to a connection that is gone: an exception outside any promise, which stops Node. If
// another caller waited, the connection is opened again for it and the lost transaction's next statements are written
// outside any transaction. The edits below are the least that corrects it; src/lib/server/dbLost.db.test.ts fails without any
// one of them. The 3.x versions since 3.4.9, up to this one, have the same defect; 4.x is a rewrite that does not, and to move
// to it is to remove this script, its test and its line in the Containerfile.
//
// An edit that no longer finds its text stops the installation: another version of the driver has to be looked at.
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const VERSION = '3.4.11';

/** @type {{ file: string, before: string, after: string }[]} */
export const EDITS = [
	{
		// A transaction whose connection is lost remembers it, and refuses what still waited for that connection...
		file: 'src/index.js',
		before: `
      , connection
      , prepare = null
`,
		after: `
      , connection
      , lost = null
      , prepare = null
`
	},
	{
		file: 'src/index.js',
		before: `
        new Promise((_, reject) => connection.onclose = reject)
`,
		after: `
        new Promise((_, reject) => connection.onclose = e => {
          lost = e
          while (queries.length)
            queries.shift().reject(e)
          reject(e)
        })
`
	},
	{
		// ...and all it is asked afterwards, its own rollback included: that connection is gone, or already another caller's.
		file: 'src/index.js',
		before: `
        q.catch(e => uncaughtError || (uncaughtError = e))
        c.queue === full
`,
		after: `
        q.catch(e => uncaughtError || (uncaughtError = e))
        if (lost)
          return q.reject(lost)

        c.queue === full
`
	},
	{
		// A closed connection forgets what it was about to write and the error it was reading: kept, they were the first
		// thing of the next session, which then never opened, or gave the next caller an error that was not its own.
		file: 'src/connection.js',
		before: `
    clearImmediate(nextWriteTimer)
    socket.removeListener('data', data)
    socket.removeListener('connect', connected)
    idleTimer.cancel()
`,
		after: `
    clearImmediate(nextWriteTimer)
    chunk = nextWriteTimer = errorResponse = null
    socket.removeListener('data', data)
    socket.removeListener('connect', connected)
    idleTimer.cancel()
`
	},
	{
		// It refuses every query without an answer, after a reset too (some come between the socket's error and its close), and
		// forgets the last one: end() waited for its answer.
		file: 'src/connection.js',
		before: `
    !hadError && (query || sent.length) && error(Errors.connection('CONNECTION_CLOSED', options, socket))
`,
		after: `
    if (query || sent.length)
      error(Errors.connection('CONNECTION_CLOSED', options, socket))
    query = null
`
	},
	{
		// Lost while it reads the types of the database, the first thing of a session: the caller that opened it already gets
		// the error, this second copy had nobody to catch it.
		file: 'src/connection.js',
		before: `
        return fetchArrayTypes()
`,
		after: `
        return fetchArrayTypes().catch(() => {})
`
	}
];

/**
 * Applies the edits to the driver in `dir`; one already made is left as it is. Every text is looked for before anything is
 * written, so the driver is corrected whole or not at all.
 * @param {string} dir
 * @returns {number} how many edits were made
 */
export function patchPostgres(dir) {
	const { version } = JSON.parse(readFileSync(join(dir, 'package.json'), 'utf-8'));
	if (version !== VERSION)
		throw new Error(
			`postgres ${version} is installed, and scripts/patch-postgres.mjs was written for ${VERSION}: see its first lines`
		);
	/** @type {Map<string, string>} */
	const files = new Map();
	let made = 0;
	for (const { file, before, after } of EDITS) {
		const text = files.get(file) ?? readFileSync(join(dir, file), 'utf-8');
		files.set(file, text);
		if (text.split(after).length === 2) continue;
		if (text.split(before).length !== 2)
			throw new Error(`postgres ${version}: ${file} does not hold once the text to correct:${before}`);
		files.set(
			file,
			text.replace(before, () => after)
		);
		made++;
	}
	if (made) for (const [file, text] of files) writeFileSync(join(dir, file), text);
	return made;
}

if (process.argv.includes('--install')) {
	const made = patchPostgres(fileURLToPath(new URL('../node_modules/postgres', import.meta.url)));
	console.log(`postgres ${VERSION}: ${made ? `${made} corrections made` : 'already corrected'}`);
}
