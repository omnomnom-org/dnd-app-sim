// Runs the ORIGINAL TypeScript optimizer and writes two files to sim-domain/src/test/resources/reference/:
//   opt-expected.json  what its pure functions give: 90 chained genome operator steps, and the NSGA-II sort and crowding
//                      cores on tied synthetic points. OptimizerParityTest reproduces them in Java and must agree
//                      draw for draw.
//   opt-input.json     the inputs of OptimizerGoldenTest: genomes drawn by the TypeScript randomGenome, the NSGA-II run
//                      specs, and the vectors to normalize against the anchor. What the optimizer makes of them is
//                      compared with the Java engine's own golden file, not with TypeScript.
//
// It used to write the TypeScript results for those inputs as well (the solo evaluator, the NSGA-II runs and their
// reports, the adventuring day, the anchor). The golden file golden/opt.json replaced them; they are no longer written.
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
const nsga = await load('opt/nsga2.ts');
const anchor = await load('opt/anchor.ts');

const root = resolve(import.meta.dirname, '../../sim-domain/src/test/resources/reference');
const db = buildSeedDatabase();
const catalogs = new Map<number, any>();
const catalogFor = (level: number) => {
  if (!catalogs.has(level)) catalogs.set(level, loadMartialCatalog(db, level));
  return catalogs.get(level);
};
const inf = (x: number) => (x === Infinity ? 'inf' : x);
const genomeJson = (g: any) => ({ ...g }); // undefined fields are dropped by JSON.stringify

// ---- genome operators: chained so each step feeds the next ----------------------------------------------------
const cat3 = catalogFor(3);
const opsRandom = new Random(20261010);
const operators: any[] = [];
const subset = ['fighter', 'wizard', 'monk'];
for (let i = 0; i < 90; i++) {
  const classes = i % 3 === 2 ? subset : undefined;
  const g = genomeMod.randomGenome(cat3, opsRandom, `r:${i}`, classes);
  const m = genomeMod.mutate(g, cat3, opsRandom, `m:${i}`, classes);
  const m2 = genomeMod.mutate(m, cat3, opsRandom, `m2:${i}`, classes);
  const g2 = genomeMod.randomGenome(cat3, opsRandom, `r2:${i}`);
  const x = genomeMod.crossover(g, g2, cat3, opsRandom, `x:${i}`);
  operators.push({ classes: classes ?? null, g: genomeJson(g), m: genomeJson(m), m2: genomeJson(m2), g2: genomeJson(g2), x: genomeJson(x), keys: [g, m, x].map(genomeMod.genomeKey) });
}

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

// ---- pure NSGA-II cores on synthetic points (with ties) ----------------------------------------------------------
const sortRandom = new Random(20261012);
const sortCases: any[] = [];
for (let c = 0; c < 6; c++) {
  const rng = sortRandom.stream(`pts:${c}`);
  const n = 12 + c * 7;
  const points = Array.from({ length: n }, () => Array.from({ length: 6 }, () => Math.floor(rng() * (c % 2 === 0 ? 4 : 50))));
  const fronts = nsga.fastNonDominatedSort(points);
  sortCases.push({ points, fronts, crowding: fronts.map((f: number[]) => nsga.crowdingDistances(points, f).map(inf)) });
}

// ---- input: the NSGA-II runs ------------------------------------------------------------------------------------
const runSpecs = [
  { level: 3, seed: 42, populationSize: 12, generations: 4, evalRuns: 2, classes: null as string[] | null },
  { level: 3, seed: 7, populationSize: 10, generations: 3, evalRuns: 2, classes: ['fighter', 'barbarian', 'wizard', 'cleric'] },
  { level: 11, seed: 99, populationSize: 8, generations: 2, evalRuns: 2, classes: null },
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
const anchors = [3, 11].map((level) => {
  // The first vector is the anchor the TypeScript engine computes; here it is only a vector like the other two.
  const a = anchor.computeAnchor(catalogFor(level), undefined, { runs: 2 });
  return { level, vectors: [a, [0.5, 40, 0.3, -20, 1, 0], [1, 0, 0, -50, 0, 3]] };
});

const source = 'Zr0AM/dnd-app@8db9df32179604057009203c9effa5bc91c9dd6f';
writeFileSync(join(root, 'opt-expected.json'), JSON.stringify({ source, operators, sortCases }) + '\n');
writeFileSync(join(root, 'opt-input.json'), JSON.stringify({ source, builds, runs, campaignCases, anchors }) + '\n');
console.log('wrote opt-expected.json:', operators.length, 'operator chains,', sortCases.length, 'sort cases');
console.log('wrote opt-input.json:', builds.length, 'builds,', runs.length, 'runs,', campaignCases.length, 'campaign cases');
