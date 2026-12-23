// Writes sim-domain/src/test/resources/reference/opt-input.json, the inputs of OptimizerGoldenTest, with the ORIGINAL
// TypeScript optimizer: the classes each chain of genome operators is limited to, genomes drawn by the TypeScript
// randomGenome, synthetic points with ties for the NSGA-II sort, the NSGA-II run specs, and the vectors to normalize
// against the anchor. What this engine's optimizer makes of them is compared with its own golden file
// (golden/opt.json), not with TypeScript.
//
// It used to write the TypeScript results for these inputs as well. The golden file replaced them when the comparison
// with the TypeScript engine was retired; they are no longer written.
//
//   DND_APP_DIR=/path/to/dnd-app node --experimental-transform-types --import ./tools/reference/register-ts.mjs \
//     tools/reference/gen-opt.mts
//
// Upstream baseline: Zr0AM/dnd-app @ 8db9df32179604057009203c9effa5bc91c9dd6f.
import { writeFileSync } from 'node:fs';
import { join, resolve } from 'node:path';
import { pathToFileURL } from 'node:url';

const appDir = process.env.DND_APP_DIR ?? '/home/user/dnd-app';
const load = (rel: string) => import(pathToFileURL(join(appDir, 'sim/src', rel)).href);
const { Random } = await load('rng/rng.ts');
const { buildSeedDatabase } = await load('content/load-db.ts');
const { loadMartialCatalog } = await load('opt/catalog.ts');
const genomeMod = await load('opt/genome.ts');
const anchor = await load('opt/anchor.ts');

const root = resolve(import.meta.dirname, '../../sim-domain/src/test/resources/reference');
const db = buildSeedDatabase();
const catalogs = new Map<number, any>();
const catalogFor = (level: number) => {
  if (!catalogs.has(level)) catalogs.set(level, loadMartialCatalog(db, level));
  return catalogs.get(level);
};
const genomeJson = (g: any) => ({ ...g }); // undefined fields are dropped by JSON.stringify

// ---- input: the classes each of the 90 operator chains is limited to (every third chain a subset) -----------------
const subset = ['fighter', 'wizard', 'monk'];
const operators = Array.from({ length: 90 }, (_, i) => ({ classes: i % 3 === 2 ? subset : null }));

// ---- input: a genome of every class at every checkpoint ----------------------------------------------------------
const builds: any[] = [];
const buildRandom = new Random(20261011);
for (const level of [3, 5, 11, 17]) {
  const catalog = catalogFor(level);
  for (const cls of genomeMod.BUILD_CLASSES) {
    for (let i = 0; i < 4; i++) {
      const g = genomeMod.randomGenome(catalog, buildRandom, `b:${level}:${cls}:${i}`, [cls]);
      builds.push({ level, genome: genomeJson(g) });
    }
  }
}

// ---- input: synthetic points with ties, for the NSGA-II sort and crowding cores ----------------------------------
const sortRandom = new Random(20261012);
const sortCases: any[] = [];
for (let c = 0; c < 6; c++) {
  const rng = sortRandom.stream(`pts:${c}`);
  const n = 12 + c * 7;
  const points = Array.from({ length: n }, () => Array.from({ length: 6 }, () => Math.floor(rng() * (c % 2 === 0 ? 4 : 50))));
  sortCases.push({ points });
}

// ---- input: the NSGA-II runs ------------------------------------------------------------------------------------
// The first three are the runs the comparison with the TypeScript engine used. With the monsters the Java service
// plays, the two at level 3 end with one or two builds and no run ends with a rank but 0, so the last two were added:
// they end with several builds on more than one rank. Choose such runs again when the scenario library is re-tuned
// or the engine plays fights differently. They were chosen again when creatures began to walk cell by cell and to
// keep to one cell each: at level 3 the first seed from the old one upward that still gives such a run (16, was 11);
// at level 5 four generations in place of six, because after six every build of a run stood on the front for every
// seed from 1 to 20, and the first seed whose run also has an order both rescorings change and builds that clear a
// day (6, was 1).
const runSpecs = [
  { level: 3, seed: 42, populationSize: 12, generations: 4, evalRuns: 2, classes: null as string[] | null },
  { level: 3, seed: 7, populationSize: 10, generations: 3, evalRuns: 2, classes: ['fighter', 'barbarian', 'wizard', 'cleric'] },
  { level: 11, seed: 99, populationSize: 8, generations: 2, evalRuns: 2, classes: null },
  { level: 3, seed: 16, populationSize: 16, generations: 6, evalRuns: 2, classes: null },
  { level: 5, seed: 6, populationSize: 16, generations: 4, evalRuns: 8, classes: null },
];
const runs = runSpecs.map((spec) => ({
  spec,
  config: { level: spec.level, seed: spec.seed, populationSize: spec.populationSize, generations: spec.generations, evalRuns: spec.evalRuns },
}));

// ---- input: the builds for the adventuring day, and the vectors to normalize against the anchor ------------------
const campaignCases: any[] = [];
const campRandom = new Random(20261013);
for (const level of [3, 11]) {
  const catalog = catalogFor(level);
  for (const cls of ['fighter', 'barbarian', 'wizard', 'warlock', 'sorcerer', 'monk', 'paladin', 'druid']) {
    const g = genomeMod.randomGenome(catalog, campRandom, `c:${level}:${cls}`, [cls]);
    campaignCases.push({ level, genome: genomeJson(g) });
  }
}
// At levels 3 and 11 almost no build clears a day against the monsters the Java service plays. At level 5 some do
// and some do not, so the 48 level-5 builds above are given an adventuring day as well.
for (const b of builds) {
  if (b.level === 5) campaignCases.push({ level: 5, genome: b.genome });
}
const anchors = [3, 11].map((level) => {
  // The first vector is the anchor the TypeScript engine computes; here it is only a vector like the other two.
  const a = anchor.computeAnchor(catalogFor(level), undefined, { runs: 2 });
  return { level, vectors: [a, [0.5, 40, 0.3, -20, 1, 0], [1, 0, 0, -50, 0, 3]] };
});

const source = 'Zr0AM/dnd-app@8db9df32179604057009203c9effa5bc91c9dd6f';
writeFileSync(join(root, 'opt-input.json'), JSON.stringify({ source, operators, builds, sortCases, runs, campaignCases, anchors }) + '\n');
console.log('wrote opt-input.json:', operators.length, 'operator chains,', builds.length, 'builds,', sortCases.length, 'sort cases,', runs.length, 'runs,', campaignCases.length, 'campaign cases');
