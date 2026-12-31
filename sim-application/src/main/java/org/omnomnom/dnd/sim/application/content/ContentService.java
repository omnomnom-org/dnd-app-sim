package org.omnomnom.dnd.sim.application.content;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.content.build.Background;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.Feat;
import org.omnomnom.dnd.sim.domain.content.build.FeatPlay;
import org.omnomnom.dnd.sim.domain.content.build.FeatRules;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoice;
import org.omnomnom.dnd.sim.domain.content.build.ItemListing;
import org.omnomnom.dnd.sim.domain.content.build.ItemRules;
import org.omnomnom.dnd.sim.domain.content.build.SpellList;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.build.SpellRules;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemPlace;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.opt.report.Engine;
import org.omnomnom.dnd.sim.domain.opt.report.Reports;
import org.omnomnom.dnd.sim.domain.opt.report.RolePresets;
import org.omnomnom.dnd.sim.domain.scenario.MapLayout;
import org.omnomnom.dnd.sim.domain.scenario.Maps;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenarios;
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;

/** Read-only reference data: the CLI {@code browse} mode, plus monsters, weapons, armors, maps and party templates. */
public final class ContentService {

    public record ClassView(BuildClass slug, String subclass, String kind) {}

    public record RoleView(String name, Map<String, Double> weights, boolean partyOnly) {}

    public record EnemyView(String monsterSlug, int count) {}

    /**
     * @param budget the XP the encounter could spend: the budget of one character of the level at the difficulty,
     *     times {@code partySize}
     * @param xp the XP of its enemies
     * @param partySize the number of characters it is sized for: 1 for a solo scenario
     */
    public record ScenarioView(String id, int level, String kind, String difficulty, String shape, String mapId, int xp, int budget,
            int partySize, List<EnemyView> enemies) {}

    /**
     * @param creatureType the creature type in lower case ("humanoid", "fiend")
     * @param attacksPerTurn how many attacks its Attack action makes at most
     * @param fidelity how much of its stat block the engine plays
     */
    public record MonsterView(String slug, String name, double cr, int ac, int hp, boolean hasAttack, int legendaryActions,
            String creatureType, int attacksPerTurn, FidelityView fidelity) {}

    /**
     * @param tier {@code full}, {@code partial} or {@code minimal}
     * @param gaps the rows of the stat block the engine does not play
     */
    public record FidelityView(String tier, List<GapView> gaps) {}

    /** @param section where the row sits in the stat block ({@code action}, {@code trait}, {@code on-hit}, ...) */
    public record GapView(String section, String name) {}

    public record MonsterPage(List<MonsterView> items, String nextCursor) {}

    public record WeaponView(String name, String category, String range, String damage, String versatileDamage, String damageType,
            List<String> properties) {}

    /**
     * What a hero of one class and level may choose among its spells; {@code ofClass} travels as {@code class}.
     *
     * @param standard the lists of the hero who chooses nothing
     * @param spells every spell a request may name, by level and id
     */
    public record SpellsView(BuildClass ofClass, int level, int highestSlot, SpellRules.Allowed allowed, SpellPicks standard,
            List<String> alwaysPrepared, List<SpellView> spells) {}

    /**
     * @param lists the classes on whose lists the spell is
     * @param usableIn the lists of a request it may be named in; travels as {@code for}
     */
    public record SpellView(String slug, String name, int level, List<String> lists, List<String> usableIn, SpellGrade grade,
            String text) {}

    /**
     * The species as heroes of one class and level may name them; {@code ofClass} travels as {@code class}. The grades and
     * sentences are those a hero of the class and level would be told.
     */
    public record SpeciesListView(BuildClass ofClass, int level, List<SpeciesView> species) {}

    /**
     * @param optionName what the SRD calls the choice among the options; null for a species with nothing to choose
     * @param options the options, each with the traits that differ by it
     * @param traits the traits that are the same whichever option is picked, those of a higher level among them
     */
    public record SpeciesView(String slug, String name, int speedFt, String optionName, List<SpeciesOptionView> options,
            List<SpeciesTraitView> traits) {}

    /**
     * @param speedFt the Speed of a hero with this option; null and left out where it is that of the species
     * @param cantrips the cantrips a hero with this option may name, the Wizard spell list for a high elf; null and left out
     *     for any other option
     */
    public record SpeciesOptionView(String slug, String name, Integer speedFt, List<SpeciesTraitView> traits,
            List<SpeciesCantripView> cantrips) {}

    /** A cantrip and what a fight plays of it for a hero of the class. */
    public record SpeciesCantripView(String slug, String name, SpellGrade grade) {}

    /** @param fromLevel the level the hero has the trait from; null and left out for one it has from the start */
    public record SpeciesTraitView(String name, Integer fromLevel, SpellGrade grade, String text) {}

    /**
     * What a hero of one class and level may choose among feats and backgrounds; {@code ofClass} travels as
     * {@code class}.
     *
     * @param slots the levels at which the class has given a hero of this level a feat
     * @param feats every feat, whether the hero may have it or not
     */
    public record FeatsView(BuildClass ofClass, int level, List<Integer> slots, List<FeatView> feats,
            List<BackgroundView> backgrounds) {}

    /**
     * @param needs what the feat asks for that the hero lacks, or a score the list does not know; null if neither
     * @param fits whether the hero has the level and the class features it asks for
     * @param raise the scores it raises; null if it raises none
     * @param choices what a request may choose of it besides its raise
     * @param grade how much of it is played, as the answer about a hero grades it
     */
    public record FeatView(String slug, String name, Feat.Category category, int minLevel, boolean repeatable, String needs,
            boolean fits, RaiseView raise, List<String> choices, SpellGrade grade, String text) {}

    /** @param of the abilities it may raise, up to {@code most} */
    public record RaiseView(int points, List<Ability> of, int most) {}

    /** @param feat the feat the background brings */
    public record BackgroundView(String slug, String name, List<Ability> abilities, String feat) {}

    /**
     * The magic items as heroes of one class and level may have them; {@code ofClass} travels as {@code class}.
     *
     * @param attunement how many items such a hero can be attuned to
     * @param items every item of the SRD that was asked for: those that are played first
     */
    public record ItemsView(BuildClass ofClass, int level, int attunement, List<ItemView> items) {}

    /**
     * @param attunement whether the item asks for attunement
     * @param place where a hero wears or holds it; null for an item that takes no place
     * @param fits whether a hero of the class and level may have it
     * @param needs why not; null if it may
     * @param grade how much of it is played
     * @param kinds null for an item of one kind
     * @param choices what a request may choose of it; null for nothing
     */
    public record ItemView(String slug, String name, String type, String rarity, boolean attunement, String place, boolean fits,
            String needs, ItemListing.AlsoFor alsoFor, SpellGrade grade, String text, List<ItemKindView> kinds,
            ItemChoicesView choices) {}

    /** One of the kinds of an item, which a request names in place of the item. */
    public record ItemKindView(String slug, String label, String rarity, String text) {}

    /**
     * @param on the weapons a magic weapon may be; null for an item that is no weapon
     * @param base the armors the item may be made as; null for an item that is not made as one of several
     */
    public record ItemChoicesView(List<String> on, List<String> base) {}

    public record ArmorView(String name, String category, int baseAc, boolean addsDex, Integer dexCap) {}

    public record MapView(String id, int width, int height, int partyCapacity, int enemyCapacity) {}

    public record PartyTemplateView(String id, List<String> roles, String flex, int weight) {}

    private final ContentCatalogs catalogs;

    public ContentService(ContentCatalogs catalogs) {
        this.catalogs = catalogs;
    }

    /** The rules and scenario libraries this service plays, for a client that holds results made earlier. */
    public Engine engine() {
        return Engine.current();
    }

    public List<ClassView> classes(int level) {
        MartialCatalog cat = catalogs.level(level).martial();
        return BuildClass.ALL_CLASSES.stream().map(c -> new ClassView(c, cat.subclassFor(c), c.isCaster() ? "caster" : "martial")).toList();
    }

    /** @param level any level a hero can be, not only a checkpoint */
    public SpellsView spells(BuildClass c, int level) {
        SpellRules rules = catalogs.heroes(level).martial().kitFor(c).spellRules();
        List<SpellView> spells = rules.offers().stream().map(ContentService::view).toList();
        return new SpellsView(c, level, rules.highestSlot(), rules.allowed(), rules.standard(), rules.alwaysPrepared(), spells);
    }

    /** The species a hero of this class and level can name, and what a fight plays of each. */
    public SpeciesListView species(BuildClass c, int level) {
        ClassKit kit = catalogs.heroes(level).martial().kitFor(c);
        SpeciesRules rules = new SpeciesRules(c.code(), level, kit.isCaster(), kit.holdsShield());
        return new SpeciesListView(c, level, SpeciesListing.of(rules, kit.spellRules().wizardCantrips()));
    }

    /** @param level any level a hero can be, not only a checkpoint */
    public FeatsView feats(BuildClass c, int level) {
        FeatRules rules = catalogs.heroes(level).martial().kitFor(c).featRules();
        List<FeatView> feats = Arrays.stream(Feat.values()).map(feat -> view(feat, rules)).toList();
        List<BackgroundView> backgrounds = Arrays.stream(Background.values())
                .map(b -> new BackgroundView(b.code(), b.title(), b.abilities(), b.feat().code()))
                .toList();
        return new FeatsView(c, level, rules.slots(), feats, backgrounds);
    }

    private static FeatView view(Feat feat, FeatRules rules) {
        FeatPlay play = FeatPlay.listed(feat);
        Feat.Raise raise = feat.raise();
        return new FeatView(feat.code(), feat.title(), feat.category(), feat.minLevel(), feat.repeatable(),
                rules.needs(feat).orElse(null), rules.fits(feat),
                raise.points() == 0 ? null : new RaiseView(raise.points(), raise.of(), raise.maximum()),
                choices(feat), play.grade(), play.text());
    }

    private static List<String> choices(Feat feat) {
        return switch (feat) {
            case ALERT -> List.of("swap");
            case MAGIC_INITIATE -> List.of("list");
            default -> List.of();
        };
    }

    private static SpellView view(SpellRules.Offer offer) {
        SpellEntry spell = offer.spell();
        return new SpellView(spell.slug(), spell.name(), spell.level(), spell.classes().stream().sorted().toList(),
                offer.lists().stream().map(SpellList::code).toList(), spell.grade(), spell.text());
    }

    /**
     * @param level any level a hero can be, not only a checkpoint
     * @param q case-insensitive part of the name or slug, or null
     */
    public ItemsView items(BuildClass c, int level, String q) {
        MartialCatalog martial = catalogs.heroes(level).martial();
        ClassKit kit = martial.kitFor(c);
        ItemRules rules = kit.itemRules();
        boolean bothHands = HeroKits.standard(c).twoHanded();
        String needle = q == null ? null : q.toLowerCase(Locale.ROOT);
        List<ItemView> items = martial.items().items().stream()
                .filter(item -> needle == null || item.slug().contains(needle)
                        || item.name().toLowerCase(Locale.ROOT).contains(needle))
                .map(item -> view(item, rules, bothHands, kit.keepsSecondWeapon()))
                .sorted(Comparator.comparingInt(ContentService::rank).thenComparing(ItemView::name))
                .toList();
        return new ItemsView(c, level, rules.attunement(), items);
    }

    private static ItemView view(MagicItem item, ItemRules rules, boolean bothHands, boolean secondWeapon) {
        ItemListing listing = rules.listing(item, null, bothHands);
        List<ItemKindView> kinds = item.play().kinds().stream()
                .map(kind -> new ItemKindView(kind.slug(), kind.label(), kind.rarity(), rules.listing(item, kind, bothHands).text()))
                .toList();
        ItemPlace place = item.limits().place();
        return new ItemView(item.slug(), item.name(), item.printed().type(), item.printed().rarity(), item.limits().attunement(),
                place == null ? null : place.code(), listing.fits(), listing.needs(), listing.alsoFor(), listing.grade(), listing.text(),
                kinds.isEmpty() ? null : kinds, listing.fits() ? choices(item, secondWeapon) : null);
    }

    private static ItemChoicesView choices(MagicItem item, boolean secondWeapon) {
        if (item.play().grade() != SpellGrade.FULL) {
            return null;
        }
        List<ItemEffect> effects = item.effectsOfFamily();
        if (effects.stream().anyMatch(ItemEffect.Weapon.class::isInstance)) {
            List<String> on = secondWeapon ? List.of(ItemChoice.MAIN, ItemChoice.SECOND) : List.of(ItemChoice.MAIN);
            return new ItemChoicesView(on, null);
        }
        return effects.stream()
                .filter(ItemEffect.IsArmor.class::isInstance)
                .map(effect -> ((ItemEffect.IsArmor) effect).armors())
                .filter(armors -> armors.size() > 1)
                .findFirst()
                .map(armors -> new ItemChoicesView(null, armors))
                .orElse(null);
    }

    /** Where an item stands in the list: those that are played first, those the hero may not have last. */
    private static int rank(ItemView item) {
        if (!item.fits()) {
            return 3;
        }
        return switch (item.grade()) {
            case FULL, PARTIAL -> 0;
            case NOT_PLAYED -> 1;
            case NO_EFFECT -> 2;
        };
    }

    public List<RoleView> roles() {
        List<RoleView> out = new ArrayList<>();
        out.add(new RoleView("equal", Reports.equalWeights(), false));
        for (String name : RolePresets.names()) {
            out.add(new RoleView(name, RolePresets.weights(name), RolePresets.PARTY_ONLY.contains(name)));
        }
        return out;
    }

    /**
     * The party sizes the encounter endpoint takes, and so the sizes a party scenario can be listed for. The web
     * adapter holds a request to them and answers any other size with {@code 400 invalid-request}, as it does a bad
     * level: that is the one refusal there is.
     */
    public static final int MIN_PARTY_SIZE = 1;
    public static final int MAX_PARTY_SIZE = 6;

    /**
     * The solo scenarios of a level, then its party scenarios as they are sized for a party of {@code partySize}: a
     * party scenario's enemies follow from the party's budget, so they are listed for one size at a time.
     *
     * @param partySize from {@link #MIN_PARTY_SIZE} to {@link #MAX_PARTY_SIZE}
     */
    public List<ScenarioView> scenarios(int level, int partySize) {
        ContentCatalogs.LevelContent content = catalogs.level(level);
        Stream<ScenarioView> solo = content.martial().scenarios().stream()
                .map(s -> new ScenarioView(s.id(), level, "solo", s.difficulty().code(), s.shape().code(), s.mapId(), s.xp(), s.budget(), 1,
                        enemies(s.plan())));
        Stream<ScenarioView> party = PartyScenarios.load(catalogs.monsters(), catalogs.xpByChallengeRating(), partySize, level).stream()
                .map(s -> new ScenarioView(s.id(), level, "party", s.difficulty().code(), s.shape().code(), Maps.PARTY_FIELD_ID, s.xp(),
                        s.budget(), partySize, enemies(s.plan())));
        return Stream.concat(solo, party).toList();
    }

    /** The monsters of a plan as counts by slug, in placement order. */
    private static List<EnemyView> enemies(List<MonsterTemplate> plan) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        plan.forEach(t -> counts.merge(t.slug(), 1, Integer::sum));
        return counts.entrySet().stream().map(e -> new EnemyView(e.getKey(), e.getValue())).toList();
    }

    /**
     * A page of monsters ordered by slug.
     *
     * @param q case-insensitive substring of the name or slug, or null
     * @param cursor the last slug of the previous page (exclusive), or null
     */
    public MonsterPage monsters(String q, Double minCr, Double maxCr, int limit, String cursor) {
        String needle = q == null ? null : q.toLowerCase(Locale.ROOT);
        List<MonsterTemplate> matches = catalogs.monsters().all().stream()
                .filter(t -> needle == null || t.slug().contains(needle) || t.name().toLowerCase(Locale.ROOT).contains(needle))
                .filter(t -> minCr == null || t.cr() >= minCr)
                .filter(t -> maxCr == null || t.cr() <= maxCr)
                .filter(t -> cursor == null || t.slug().compareTo(cursor) > 0)
                .sorted(Comparator.comparing(MonsterTemplate::slug))
                .toList();
        List<MonsterTemplate> page = matches.subList(0, Math.min(limit, matches.size()));
        String next = matches.size() > limit ? page.get(page.size() - 1).slug() : null;
        return new MonsterPage(page.stream().map(ContentService::view).toList(), next);
    }

    private static MonsterView view(MonsterTemplate t) {
        MonsterFidelity fidelity = t.fidelity();
        return new MonsterView(
                t.slug(), t.name(), t.cr(), t.ac(), t.maxHp(), !t.attacks().isEmpty(), t.legendaryActions(), t.creatureType(),
                t.attacks().isEmpty() ? 0 : t.attacksPerTurn(),
                new FidelityView(
                        fidelity.tier().code(),
                        fidelity.gaps().stream().map(g -> new GapView(g.section(), g.name())).toList()));
    }

    public List<WeaponView> weapons(int level) {
        return catalogs.level(level).martial().weapons().stream().map(ContentService::view).toList();
    }

    public List<ArmorView> armors(int level) {
        return catalogs.level(level).martial().armors().stream()
                .map((ArmorInfo a) -> new ArmorView(a.name(), a.category().name().toLowerCase(Locale.ROOT), a.baseAc(), a.addsDex(), a.dexCap()))
                .toList();
    }

    public List<MapView> maps() {
        return Maps.all().stream().map(ContentService::view).toList();
    }

    public List<PartyTemplateView> partyTemplates() {
        return PartyTemplate.ALL.stream()
                .map(t -> new PartyTemplateView(t.id(), t.roles().stream().map(Coded::code).toList(), t.flex().code(), t.weight()))
                .toList();
    }

    private static String notation(int count, int sides) {
        return count + "d" + sides;
    }

    private static WeaponView view(WeaponInfo w) {
        return new WeaponView(
                w.name(),
                w.category().name().toLowerCase(Locale.ROOT),
                w.range().name().toLowerCase(Locale.ROOT),
                notation(w.diceCount(), w.diceSides()),
                w.versatileDiceCount() == null ? null : notation(w.versatileDiceCount(), w.versatileDiceSides()),
                w.damageType().code(),
                w.properties().stream().map(p -> p.name().toLowerCase(Locale.ROOT).replace('_', '-')).sorted().toList());
    }

    private static MapView view(MapLayout m) {
        return new MapView(m.id(), m.grid().width(), m.grid().height(), m.partyStarts().size(), m.enemyStarts().size());
    }
}
