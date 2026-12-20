const DEFAULT_API_URL = "http://localhost:8080/api";

export function apiUrl(): Cypress.Chainable<string> {
  return cy.env(["API_URL"]).then((env) => {
    const url = String(env.API_URL || DEFAULT_API_URL);
    let end = url.length;
    while (end > 0 && url[end - 1] === "/") end -= 1;
    return url.slice(0, end);
  });
}
