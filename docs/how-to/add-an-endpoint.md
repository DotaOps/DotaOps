# Add an endpoint

Add a new `/api` route to the backend, with its access rule, its tests and its entry in the OpenAPI document.

> **Status:** current · **Verified:** 11 December 2026 at `8a1904c` · **Last executed:** 11 December 2026, the test
> and OpenAPI commands of steps 6 and 7 on the existing example; no new route was added

Back to [How-to guides](README.md).

The example on this page is a real route: `GET /api/me/notifications/unread-count`, the number of unread
notifications in the header. Every file it names exists.

## Before you start

- You can run the backend tests: see [backend/README.md](../../backend/README.md).
- You know who may call the route: anyone, any signed-in user, or one platform role (`PLAYER`, `ORGANIZER`,
  `ADMIN`), and whether a check on the object follows (captain, tournament staff, owner). See
  [Authorization](../architecture/authorization.md).
- Pick the path. Its prefix decides the area tag in the OpenAPI document and the rule that applies by default:

| Prefix | Area tag | Rule when you add none |
| --- | --- | --- |
| `/api/public/`, `/api/lookups/` | `public` | Signed in only. A public `GET` must be added to the `permitAll()` list |
| `/api/me/` | `me` | Any signed-in user |
| `/api/organizer/` | `organizer` | `ORGANIZER` or `ADMIN` |
| `/api/admin/` | `admin` | `ADMIN` |
| Anything else | `player` | Signed in only; `GET` on `/api/tournaments/**`, `/api/teams/**`, `/api/matches/**`, `/api/profiles/**` and `/api/analytics/**` is open to anyone |

## Steps

The paths are under `backend/src/main/java/si/um/feri/dotaops/backend/`, in the package of the feature:
`web/` for the controller and its records, `service/` for the logic, `repository/` for the SQL.

1. **Add the response record** in `web/`. Return only the fields the caller needs, never a whole row.

   ```java
   public record NotificationUnreadCountResponse(long unreadCount) {
   }
   ```

2. **Add the query** to the repository. Repositories use `JdbcTemplate` with plain SQL and `?` parameters; there
   is no JPA. The example is `NotificationOutboxRepository.countInApp`.

3. **Add the service method.** It owns the transaction, finds the caller and checks the object.

   ```java
   @Transactional(readOnly = true)
   public NotificationUnreadCountResponse unreadCount() {
       UUID profileId = currentUserProvider.requireProfileId();
       return new NotificationUnreadCountResponse(notificationOutboxRepository.countInApp(profileId).unread());
   }
   ```

   - Put every write in `@Transactional`. The audit trigger learns who acted only when a transaction starts; see
     [audit-log.md](../reference/audit-log.md).
   - Answer errors with the shared exceptions in `common/error/`:

   | Status | Throw |
   | --- | --- |
   | 400 | `BadRequestException`; a failed `@Valid` check gives 400 by itself |
   | 403 | Spring's `AccessDeniedException`, from the object check |
   | 404 | `ResourceNotFoundException`, also for an object the caller may not see |
   | 409 | `ConflictException`, or `StaleStateException` for a changed version |

4. **Add the controller method.** It is package-private and wraps the result in `ApiResponse`.

   ```java
   @GetMapping("/unread-count")
   ApiResponse<NotificationUnreadCountResponse> unreadCount() {
       return ApiResponse.of(notificationService.unreadCount());
   }
   ```

   A request body is a record with Jakarta validation annotations, taken as `@Valid @RequestBody`. A list is a
   `PageResponse` from `common/pagination/`.

5. **Add the access rule**, if the default of your prefix is wrong. Open `config/SecurityConfig.java`. The first
   rule that matches wins, so put the new rule above the broad ones at the end:

   ```java
   .requestMatchers(HttpMethod.GET, "/api/me/example").hasRole("PLAYER")
   ```

   The example needed no rule: `/api/me/**` already lets any signed-in user in.

6. **Test it.** The test classes are under `backend/src/test/java/si/um/feri/dotaops/backend/`.

   | Test | What it proves | Example |
   | --- | --- | --- |
   | Service unit test | The logic, with `Mockito.mock` for the repository | `dashboard/service/DashboardServiceTest` |
   | Controller test | 401 without a token, and the body with one | `notification/web/NotificationControllerTest` |
   | Integration test | The SQL, on PostgreSQL | `integration/NotificationInboxIntegrationTest` |
   | Security matrix row | Each role gets the right status | `integration/SecurityMatrixApiIntegrationTest` |

   - An integration test ends in `IntegrationTest`, extends `PostgresIntegrationTestSupport`, and declares
     `@ActiveProfiles("integration")` and `@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")`.
   - A matrix row is one line in `matrix()`: `row(Role.PLAYER, "GET", "/api/me/profile", null, 200)`.
   - `TestSuiteHygieneTest` fails the build on `Thread.sleep`, `@Disabled` and assumptions.

   Run the controller test from `backend/`:

   ```powershell
   .\mvnw.cmd test "-Dspring.profiles.active=test" "-Dtest=NotificationControllerTest"
   ```

   ```text
   Tests run: 13, Failures: 0, Errors: 0, Skipped: 0
   ```

   The integration tests need a database: see [backend/README.md](../../backend/README.md).

7. **Regenerate the OpenAPI document** from `backend/`, then commit `docs/api/openapi.json` with the code:

   ```powershell
   .\mvnw.cmd test "-Dspring.profiles.active=test" "-Dtest=OpenApiDocumentTest" "-Dopenapi.update=true"
   ```

   The test reads the access of the route from the real rules in `SecurityConfig`. You never write
   `x-dotaops-roles` by hand. See [docs/api/README.md](../api/README.md).

8. **Call it from the frontend**, if a page needs it. Use the helpers in `frontend/src/lib/api.ts`, with the path
   without `/api`:

   ```ts
   await getApiAuthenticated<unknown>("/me/notifications/unread-count", undefined, { signal });
   ```

   `getApi` is for public routes and `getPagedApi` for lists.

## Check that it worked

Run the OpenAPI test without the update flag. It passes only when the committed document matches the backend:

```powershell
.\mvnw.cmd test "-Dspring.profiles.active=test" "-Dtest=OpenApiDocumentTest"
```

```text
Tests run: 4, Failures: 0, Errors: 0, Skipped: 0
```

`git diff docs/api/openapi.json` shows your operation, with its area tag and, for a protected route, its
`x-dotaops-roles`.

## If it fails

| Symptom | Cause | Fix |
| --- | --- | --- |
| `theCommittedDocumentMatchesTheBackend` fails | `openapi.json` was not regenerated | Run step 7. The generated copy is in `backend/target/openapi.json` |
| `theDocumentIsValidAndComplete` fails for a route under `/api/public/` | The route asks for a login | Add its `GET` to the `permitAll()` list in `SecurityConfig` |
| `theDocumentIsValidAndComplete` fails for a route under `/api/admin/` | A rule above the admin rule lets other roles in | Move or narrow that rule |
| `documentedAccessMatchesRuntimeBehaviour` fails | The route answers a status that its rule does not predict | Check that the service throws the exceptions in step 3 and does not catch them |
| A role that should pass gets 403 | A broader rule matched first | Put the specific rule above it |
| `TestSuiteHygieneTest` fails | A new test sleeps, is disabled, or is an integration test with another name | Follow the rules in step 6 |
| An audit row has no actor | The write ran outside a transaction | Add `@Transactional` to the service method |

Related: [API conventions](../architecture/api-conventions.md) · [Error codes](../reference/error-codes.md) ·
[Roles and permissions](../reference/roles-and-permissions.md)
