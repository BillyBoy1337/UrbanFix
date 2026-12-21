package pt.urbanfix.frontend;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.support.RedirectAttributesModelMap;
import pt.urbanfix.shared.AccountContracts.Theme;
import pt.urbanfix.shared.AccountContracts.ThemeUpdate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

class AccountPagesTest {
    @Test
    void themeSwitchOnlyWritesTheAppearancePreference() {
        var identity = mock(IdentityUiClient.class);
        var session = new SessionUser(UUID.randomUUID(), "citizen@urbanfix.test", "session-token");

        var result = new AccountPages(identity, mock(IncidentUiClient.class))
                .theme(session, Theme.DARK, new RedirectAttributesModelMap());

        assertThat(result).isEqualTo("redirect:/profile");
        verify(identity).changeTheme(session.authorization(), new ThemeUpdate(Theme.DARK));
        verifyNoMoreInteractions(identity);
    }
}
