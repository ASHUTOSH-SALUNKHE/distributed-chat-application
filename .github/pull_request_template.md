## Summary

<!-- Briefly describe what changed and why. -->

## Affected Services / Areas

- [ ] `EUREKA-SERVICE`
- [ ] `API-GATEWAY-SERVICE`
- [ ] `AUTH-SERVICE`
- [ ] `CORE-SERVICE`
- [ ] `NOTIFICATION-SERVICE`
- [ ] Docker / Nginx / Observability (`monitoring/`)
- [ ] Documentation / Interactive Website (`docs/`)

## Verification

- [ ] Executed `./mvnw test` / `.\mvnw.cmd test` for every affected service
- [ ] Added/updated Flyway migration if JPA entities changed (`ddl-auto: validate`)
- [ ] Verified no secrets, `.env` files, or frontend assets are included
- [ ] Updated `README.md` / `docs/js/data.js` if APIs, events, or configs changed

### Commands run & results

```text
Paste exact commands and test summaries here.
```

## Notes / Limitations

<!-- Call out any manual steps or environment dependencies not covered by automated tests. -->
