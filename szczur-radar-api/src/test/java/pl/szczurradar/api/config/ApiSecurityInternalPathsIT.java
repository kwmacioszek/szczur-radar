package pl.szczurradar.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import jakarta.servlet.http.HttpServletRequest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

import pl.szczurradar.api.TestcontainersConfiguration;
import pl.szczurradar.api.cli.MigrateCommand;
import pl.szczurradar.api.user.Role;

/**
 * The fallback chain {@code apiSecurity} on its own denies {@code /internal/**}, even to a signed-in
 * user or admin. Over HTTP {@code internalSecurity} answers these paths first, so a request through the
 * whole application would pass without the rule; this test asks {@code apiSecurity}'s own
 * authorization manager instead.
 */
@SpringBootTest(properties = MigrateCommand.ENABLE_FLYWAY)
@Import(TestcontainersConfiguration.class)
class ApiSecurityInternalPathsIT {

	@Autowired
	@Qualifier("apiSecurity")
	SecurityFilterChain apiSecurity;

	@ParameterizedTest
	@CsvSource({ "POST, /internal/pipeline-runs/daily", "GET, /internal/pipeline-runs/1", "GET, /internal/probe",
			"GET, /internal/anything/else" })
	void internalPathsAreDeniedToUserAndAdmin(String method, String path) {
		HttpServletRequest request = new MockHttpServletRequest(method, path);
		assertThat(apiSecurity.matches(request)).as("apiSecurity takes %s %s", method, path).isTrue();

		assertThat(decide(signedIn(Role.USER), request).isGranted()).as("user on %s %s", method, path).isFalse();
		assertThat(decide(signedIn(Role.ADMIN), request).isGranted()).as("admin on %s %s", method, path).isFalse();
	}

	/** The manager itself still grants an ordinary route to a signed-in user: the denial is the rule's. */
	@Test
	void ordinaryRouteIsGrantedToUser() {
		HttpServletRequest request = new MockHttpServletRequest("GET", "/api/freshness");

		assertThat(decide(signedIn(Role.USER), request).isGranted()).isTrue();
	}

	private AuthorizationResult decide(Authentication authentication, HttpServletRequest request) {
		List<AuthorizationFilter> filters = apiSecurity.getFilters()
			.stream()
			.filter(AuthorizationFilter.class::isInstance)
			.map(AuthorizationFilter.class::cast)
			.toList();
		assertThat(filters).hasSize(1);
		AuthorizationManager<HttpServletRequest> manager = filters.getFirst().getAuthorizationManager();
		return manager.authorize(() -> authentication, request);
	}

	private static Authentication signedIn(Role role) {
		return UsernamePasswordAuthenticationToken.authenticated("someone@example.com", null,
				List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
	}

}
