// Dumps what the TypeScript seed loaders produce from the seed database, so the Java loaders can be compared with them:
//   - every weapon and armor, every class, class progression and spell slots for all 12 classes at levels 1-19
//   - the XP-by-challenge-rating table
//
// It used to write a hash of every monster template the TypeScript compiler produces as well. The Java compiler plays
// far more of a stat block than that one did, and its templates are held to the golden file golden/monsters.json.
//
//   DND_APP_DIR=/path/to/dnd-app node --experimental-transform-types --import ./tools/reference/register-ts.mjs \
//     tools/reference/gen-content.mts
//
// Upstream baseline: Zr0AM/dnd-app @ 8db9df32179604057009203c9effa5bc91c9dd6f.
import { writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const appDir = process.env.DND_APP_DIR ?? '/home/user/dnd-app';
const load = (rel: string) => import(pathToFileURL(join(appDir, 'sim/src', rel)).href);
const db = await load('content/load-db.ts');

const database = db.buildSeedDatabase();
const CLASSES = ['fighter', 'barbarian', 'rogue', 'ranger', 'paladin', 'monk', 'wizard', 'cleric', 'bard', 'sorcerer', 'warlock', 'druid'];

// ---- equipment
const names = (sql: string) => (database.prepare(sql).all() as any[]).map((r) => r.n as string);
const weapons = names('SELECT e.equipmentName n FROM Weapon w JOIN Equipment e USING (equipmentID) ORDER BY e.equipmentName').map((n) => db.loadWeapon(database, n));
const armors = names('SELECT e.equipmentName n FROM Armor a JOIN Equipment e USING (equipmentID) ORDER BY e.equipmentName').map((n) => db.loadArmor(database, n));

// ---- classes, progression, slots
const classes = CLASSES.map((slug) => db.loadClass(database, slug));
const progression: Record<string, any> = {};
const slots: Record<string, any> = {};
for (const slug of CLASSES) {
  for (let level = 1; level <= 19; level++) {
    progression[`${slug}@${level}`] = db.loadProgression(database, slug, level);
    slots[`${slug}@${level}`] = db.loadSpellSlots(database, slug, level);
  }
}
const xp = Object.fromEntries((database.prepare('SELECT crValue, xp FROM ChallengeRating').all() as any[]).map((r) => [String(r.crValue), r.xp]));

database.close();
const out = {
  source: 'Zr0AM/dnd-app@8db9df32179604057009203c9effa5bc91c9dd6f',
  weapons,
  armors,
  classes,
  progression,
  slots,
  xp,
};
const dest = resolve(import.meta.dirname, '../../sim-content/src/test/resources/reference/content.json');
writeFileSync(dest, JSON.stringify(out, null, 0) + '\n');
console.log('weapons', weapons.length, 'armors', armors.length, 'classes', classes.length);
console.log('wrote', dest);
