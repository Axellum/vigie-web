// Records the API's table of credits (`CREDITS` of vigie-api's app/attribution.py: key, whose words, text) into
// e2e/fixtures/api-credits.json, which src/lib/credits.test.ts reads: a credit whose words are Vigie's own ("ours") must have its
// French text in src/lib/creditsFr.ts. Run it again when the API changes its credits:
//   node scripts/record-api-credits.mjs <folder of a vigie-api checkout>
// The table is read by Python from the file alone (it imports the standard library only), never from a running API.
import { execFileSync } from 'node:child_process';
import { writeFileSync } from 'node:fs';
import { join } from 'node:path';

const api = process.argv[2];
if (!api) {
	console.error('usage: node scripts/record-api-credits.mjs <folder of a vigie-api checkout>');
	process.exit(2);
}
const file = join(api, 'app', 'attribution.py');
const python = process.env.PYTHON ?? (process.platform === 'win32' ? 'python' : 'python3');
const code = [
	'import json, runpy, sys',
	'credits = runpy.run_path(sys.argv[1])["CREDITS"]',
	'print(json.dumps([{"key": k, "wording": c.wording, "text": c.text} for k, c in sorted(credits.items())], ensure_ascii=False))'
].join('\n');
const table = JSON.parse(execFileSync(python, ['-I', '-c', code, file], { encoding: 'utf-8' }));
const out = join(import.meta.dirname, '..', 'e2e', 'fixtures', 'api-credits.json');
writeFileSync(out, `${JSON.stringify(table, null, '\t')}\n`);
console.log(`${table.length} credits written to ${out}`);
