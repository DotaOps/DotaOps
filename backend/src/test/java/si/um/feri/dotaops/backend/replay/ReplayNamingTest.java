package si.um.feri.dotaops.backend.replay;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ReplayNamingTest {

    @Test
    void idsAreDeterministicPerKey() {
        assertThat(ReplayNaming.id("team:7119388")).isEqualTo(ReplayNaming.id("team:7119388"));
        assertThat(ReplayNaming.id("team:7119388")).isNotEqualTo(ReplayNaming.id("team:7119389"));
    }

    @Test
    void handleThatFitsIsTriedFirstThenTheAccountSuffix() {
        assertThat(ReplayNaming.nicknameCandidates("  Yatoro  ", 321580662L))
                .containsExactly("Yatoro", "Yatoro-321580662");
    }

    @Test
    void tooShortHandleOnlyGetsTheSuffixedNickname() {
        assertThat(ReplayNaming.nicknameCandidates("y", 1L)).containsExactly("y-1");
        assertThat(ReplayNaming.nicknameCandidates("   ", 7L)).containsExactly("player-7");
    }

    @Test
    void tooLongHandleIsShortenedToFortyCharactersWithItsSuffix() {
        String handle = "x".repeat(60);

        assertThat(ReplayNaming.nicknameCandidates(handle, 123456789L))
                .singleElement()
                .satisfies(nickname -> {
                    assertThat(nickname).endsWith("-123456789");
                    assertThat(nickname.codePointCount(0, nickname.length())).isEqualTo(ReplayNaming.NICKNAME_MAX);
                });
    }

    @Test
    void lengthIsCountedInCharactersNotUtf16Units() {
        String handle = "医者watson`";

        assertThat(ReplayNaming.nicknameCandidates(handle, 5L)).first().isEqualTo(handle);
    }

    @Test
    void teamNamesFitTheConstraint() {
        assertThat(ReplayNaming.teamNameCandidates("OG", 2586976L)).containsExactly("OG", "OG (2586976)");
        assertThat(ReplayNaming.teamNameCandidates("X", 9L)).first().isEqualTo("Team X");
        assertThat(ReplayNaming.teamNameCandidates("n".repeat(100), 9L))
                .allSatisfy(name -> assertThat(name.length()).isLessThanOrEqualTo(ReplayNaming.TEAM_NAME_MAX));
    }

    @Test
    void slugsAreAsciiKebabCaseWithAKeyedFallback() {
        assertThat(ReplayNaming.slugify("The International 2026")).isEqualTo("the-international-2026");
        assertThat(ReplayNaming.slugify("Équipe Ñandú!")).isEqualTo("equipe-nandu");
        assertThat(ReplayNaming.slugCandidates("TEAM VISION", "team-1")).containsExactly("team-vision", "team-vision-team-1");
        assertThat(ReplayNaming.slugCandidates("雨", "team-42")).containsExactly("team-42");
    }
}
