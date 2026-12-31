package org.omnomnom.dnd.sim.domain.content.build;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Coded;

/**
 * The backgrounds of the SRD 5.2.1: the three abilities a hero of one may raise and the feat it brings. A background
 * raises one of them by 2 and another by 1, or all three by 1, to at most 20. A test holds this list against the seed.
 */
public enum Background implements Coded {
    ACOLYTE("acolyte", "Acolyte", List.of(Ability.INT, Ability.WIS, Ability.CHA), Feat.MAGIC_INITIATE, "cleric"),
    CRIMINAL("criminal", "Criminal", List.of(Ability.DEX, Ability.CON, Ability.INT), Feat.ALERT, null),
    SAGE("sage", "Sage", List.of(Ability.CON, Ability.INT, Ability.WIS), Feat.MAGIC_INITIATE, "wizard"),
    SOLDIER("soldier", "Soldier", List.of(Ability.STR, Ability.DEX, Ability.CON), Feat.SAVAGE_ATTACKER, null);

    private final String code;
    private final String title;
    private final List<Ability> abilities;
    private final Feat feat;
    private final String spellList;

    Background(String code, String title, List<Ability> abilities, Feat feat, String spellList) {
        this.code = code;
        this.title = title;
        this.abilities = abilities;
        this.feat = feat;
        this.spellList = spellList;
    }

    /** The seed's slug. */
    @Override
    public String code() {
        return code;
    }

    /** The name a person reads. */
    public String title() {
        return title;
    }

    public List<Ability> abilities() {
        return abilities;
    }

    public Feat feat() {
        return feat;
    }

    /** The spell list of its Magic Initiate; empty for a background with another feat. */
    public Optional<String> spellList() {
        return Optional.ofNullable(spellList);
    }

    public static Optional<Background> bySlug(String slug) {
        return Arrays.stream(values()).filter(background -> background.code.equals(slug)).findFirst();
    }
}
