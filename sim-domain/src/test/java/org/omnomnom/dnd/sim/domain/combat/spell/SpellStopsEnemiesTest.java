package org.omnomnom.dnd.sim.domain.combat.spell;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;

/** Which spells are there to take enemies out rather than to damage them: what Alert's swap counts first. */
class SpellStopsEnemiesTest {

    @Test
    void aControlSpellStopsEnemies() {
        assertThat(List.of(SpellCatalog.HOLD_PERSON, SpellCatalog.ENTANGLE)).isNotEmpty().allMatch(Spell::stopsEnemies);
    }

    /** One spell of every other kind: damage by attack and by save, healing, a buff, a mark, a ward and a strike. */
    @Test
    void noOtherKindOfSpellDoes() {
        assertThat(List.of(SpellCatalog.FIRE_BOLT, SpellCatalog.FIREBALL, SpellCatalog.CURE_WOUNDS, SpellCatalog.BLESS,
                        SpellCatalog.HUNTERS_MARK, SpellCatalog.SHIELD, SpellCatalog.ENSNARING_STRIKE))
                .isNotEmpty()
                .noneMatch(Spell::stopsEnemies);
    }
}
