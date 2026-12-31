package org.omnomnom.dnd.sim.adapter.in.web.content;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.omnomnom.dnd.sim.adapter.in.web.error.RequestValidationException;
import org.omnomnom.dnd.sim.adapter.in.web.validation.ValidLevel;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.content.ContentService;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.report.Engine;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Read-only reference data (the CLI {@code browse} mode and the lists a client needs to build requests). */
@RestController
@RequestMapping("/api/v1/content")
class ContentController {

    private static final String CLASS_PATTERN =
            "barbarian|bard|cleric|druid|fighter|monk|paladin|ranger|rogue|sorcerer|warlock|wizard";

    private final ContentService content;

    ContentController(ContentService content) {
        this.content = content;
    }

    @GetMapping("/engine")
    Engine engine() {
        return content.engine();
    }

    @GetMapping("/classes")
    List<ContentService.ClassView> classes(@RequestParam @ValidLevel int level) {
        return content.classes(level);
    }

    @GetMapping("/spells")
    ContentService.SpellsView spells(
            @RequestParam("class") String heroClass,
            @RequestParam @Min(ContentCatalogs.LOWEST_LEVEL) @Max(ContentCatalogs.HIGHEST_LEVEL) int level) {
        return content.spells(heroClass(heroClass), level);
    }

    @GetMapping("/feats")
    ContentService.FeatsView feats(
            @RequestParam("class") String heroClass,
            @RequestParam @Min(ContentCatalogs.LOWEST_LEVEL) @Max(ContentCatalogs.HIGHEST_LEVEL) int level) {
        return content.feats(heroClass(heroClass), level);
    }

    @GetMapping("/species")
    ContentService.SpeciesListView species(
            @RequestParam("class") String heroClass,
            @RequestParam @Min(ContentCatalogs.LOWEST_LEVEL) @Max(ContentCatalogs.HIGHEST_LEVEL) int level) {
        return content.species(heroClass(heroClass), level);
    }

    @GetMapping("/items")
    ContentService.ItemsView items(
            @RequestParam("class") String heroClass,
            @RequestParam @Min(ContentCatalogs.LOWEST_LEVEL) @Max(ContentCatalogs.HIGHEST_LEVEL) int level,
            @RequestParam(required = false) String q) {
        return content.items(heroClass(heroClass), level, q);
    }

    /** The class is checked here and not by annotation: the refusal then names {@code class}, not the argument. */
    private static BuildClass heroClass(String code) {
        if (!code.matches(CLASS_PATTERN)) {
            throw new RequestValidationException(List.of(new FieldError("class", "must be one of the twelve classes", "Pattern")));
        }
        return BuildClass.fromCode(code);
    }

    @GetMapping("/roles")
    List<ContentService.RoleView> roles() {
        return content.roles();
    }

    @GetMapping("/scenarios")
    List<ContentService.ScenarioView> scenarios(
            @RequestParam @ValidLevel int level,
            @RequestParam(defaultValue = "4") @Min(ContentService.MIN_PARTY_SIZE) @Max(ContentService.MAX_PARTY_SIZE) int partySize) {
        return content.scenarios(level, partySize);
    }

    @GetMapping("/monsters")
    ContentService.MonsterPage monsters(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) @DecimalMin("0") Double minCr,
            @RequestParam(required = false) @DecimalMin("0") Double maxCr,
            @RequestParam(defaultValue = "100") @Min(1) @Max(400) int limit,
            @RequestParam(required = false) String cursor) {
        return content.monsters(q, minCr, maxCr, limit, cursor);
    }

    @GetMapping("/weapons")
    List<ContentService.WeaponView> weapons(@RequestParam @ValidLevel int level) {
        return content.weapons(level);
    }

    @GetMapping("/armors")
    List<ContentService.ArmorView> armors(@RequestParam @ValidLevel int level) {
        return content.armors(level);
    }

    @GetMapping("/maps")
    List<ContentService.MapView> maps() {
        return content.maps();
    }

    @GetMapping("/party-templates")
    List<ContentService.PartyTemplateView> partyTemplates() {
        return content.partyTemplates();
    }
}
