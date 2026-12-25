// Records the API's credits into src/lib/server/apiCredits.json (key, whose words, text), which the page /sources shows and src/lib/credits.test.ts reads: a
// credit whose words are Vigie's own ("ours") must have its French text in src/lib/creditsFr.ts. They are the table of credits
// (`CREDITS` of vigie-api's app/attribution.py), then the credits of the services of the WMO registry the API puts on their
// warnings (`TERMS` of app/collectors/swic_terms.py, keyed "wmo:<service>"; those that take a text of the table are not
// repeated), and the template of the credit of a service none of them knows ("wmo:*", its issuer as "{issuer}"). Run it again
// when the API changes its credits:
//   node scripts/record-api-credits.mjs <folder of a vigie-api checkout>
// The tables are read by Python from the files alone (they import the standard library only), never from a running API.
import { execFileSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { join } from 'node:path';

const api = process.argv[2];
if (!api) {
	console.error('usage: node scripts/record-api-credits.mjs <folder of a vigie-api checkout>');
	process.exit(2);
}
const python = process.env.PYTHON ?? (process.platform === 'win32' ? 'python' : 'python3');
const code = [
	'import json, sys',
	'sys.path.insert(0, sys.argv[1])',
	'from app.attribution import CREDITS',
	'from app.collectors.swic_terms import TERMS, UNVERIFIED_CREDIT',
	'table = [{"key": k, "wording": c.wording, "text": c.text} for k, c in sorted(CREDITS.items())]',
	'known = {c.text for c in CREDITS.values()}',
	'table += [{"key": "wmo:" + t.source_id, "wording": t.wording, "text": t.credit} for t in sorted(TERMS, key=lambda t: t.source_id) if t.credit not in known]',
	'table.append({"key": "wmo:*", "wording": "ours", "text": UNVERIFIED_CREDIT})',
	'print(json.dumps(table, ensure_ascii=False))'
].join('\n');
const table = JSON.parse(execFileSync(python, ['-I', '-c', code, api], { encoding: 'utf-8' }));
const out = join(import.meta.dirname, '..', 'src', 'lib', 'server', 'apiCredits.json');
writeFileSync(out, `${JSON.stringify(table, null, '\t')}\n`);
console.log(`${table.length} credits written to ${out}`);
