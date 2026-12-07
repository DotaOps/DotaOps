package si.um.feri.dotaops.backend.opendota.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.opendota.domain.HeroCatalogSource;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaHeroResponse;
import si.um.feri.dotaops.backend.opendota.repository.HeroRepository;
import si.um.feri.dotaops.backend.opendota.repository.HeroUpsertCommand;
import si.um.feri.dotaops.backend.opendota.web.HeroSyncResponse;

@Service
public class HeroSyncService {

    private static final String OPEN_DOTA_HERO_NAME_PREFIX = "npc_dota_hero_";
    private static final String HERO_ASSET_BASE_URL =
            "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes";

    private final OpenDotaClient openDotaClient;
    private final HeroRepository heroRepository;

    public HeroSyncService(OpenDotaClient openDotaClient, HeroRepository heroRepository) {
        this.openDotaClient = openDotaClient;
        this.heroRepository = heroRepository;
    }

    /** Syncs the catalog from the live OpenDota hero list: the manual admin resync and the startup bootstrap. */
    @Transactional
    public HeroSyncResponse syncHeroes() {
        return syncHeroes(openDotaClient.fetchHeroes(), HeroCatalogSource.OPENDOTA);
    }

    /**
     * Makes the catalog match {@code heroes}, the source's full list: upserts each hero by {@code dota_hero_id},
     * deactivates the active heroes the list leaves out, and links imported players whose hero was missing. Every
     * hero is validated before anything is written, and the whole sync is one transaction, so a bad or empty list
     * leaves the catalog as it was.
     */
    @Transactional
    public HeroSyncResponse syncHeroes(List<OpenDotaHeroResponse> heroes, HeroCatalogSource source) {
        OffsetDateTime startedAt = OffsetDateTime.now(ZoneOffset.UTC);
        if (heroes.isEmpty()) {
            throw new OpenDotaClientException(
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "The hero list is empty; the catalog was left unchanged.");
        }

        Map<Integer, HeroUpsertCommand> commands = new LinkedHashMap<>();
        Set<Integer> duplicates = new TreeSet<>();
        for (OpenDotaHeroResponse hero : heroes) {
            HeroUpsertCommand command = toCommand(hero);
            if (commands.putIfAbsent(command.dotaHeroId(), command) != null) {
                duplicates.add(command.dotaHeroId());
            }
        }

        int insertedCount = 0;
        int updatedCount = 0;
        int unchangedCount = 0;
        for (HeroUpsertCommand command : commands.values()) {
            switch (heroRepository.upsert(command, source)) {
                case INSERTED -> insertedCount++;
                case UPDATED -> updatedCount++;
                case UNCHANGED -> unchangedCount++;
            }
        }
        heroRepository.markSynced(commands.keySet());
        List<Integer> deactivated = heroRepository.deactivateAllExcept(commands.keySet());
        heroRepository.linkPreviouslyImportedHeroes();

        return new HeroSyncResponse(
                commands.size(),
                insertedCount,
                updatedCount,
                unchangedCount,
                deactivated.stream().sorted().toList(),
                List.copyOf(duplicates),
                startedAt,
                OffsetDateTime.now(ZoneOffset.UTC));
    }

    private HeroUpsertCommand toCommand(OpenDotaHeroResponse hero) {
        if (hero.id() == null || hero.id() <= 0) {
            throw new BadRequestException("OpenDota hero id is required.");
        }
        if (!StringUtils.hasText(hero.name())) {
            throw new BadRequestException("OpenDota hero name is required.");
        }
        if (!StringUtils.hasText(hero.localizedName())) {
            throw new BadRequestException("OpenDota localized hero name is required.");
        }

        String assetName = assetName(hero.name());
        String slug = slug(assetName);

        return new HeroUpsertCommand(
                hero.id(),
                hero.name().trim(),
                hero.localizedName().trim(),
                slug,
                hero.roles(),
                HERO_ASSET_BASE_URL + "/" + assetName + ".png",
                HERO_ASSET_BASE_URL + "/icons/" + assetName + ".png",
                trimmedOrNull(hero.primaryAttr()),
                trimmedOrNull(hero.attackType()));
    }

    private static String trimmedOrNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String assetName(String openDotaName) {
        String normalized = openDotaName.trim().toLowerCase(Locale.ROOT);
        if (normalized.startsWith(OPEN_DOTA_HERO_NAME_PREFIX)) {
            return normalized.substring(OPEN_DOTA_HERO_NAME_PREFIX.length());
        }

        return normalized.replaceAll("[^a-z0-9_]+", "_").replaceAll("^_+|_+$", "");
    }

    private String slug(String assetName) {
        String slug = assetName.replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
        if (!StringUtils.hasText(slug)) {
            throw new BadRequestException("OpenDota hero slug could not be derived.");
        }

        return slug;
    }
}
