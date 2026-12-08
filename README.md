# Penvire Lab backend

> **Penvire Lab** is a learning project. It never runs in production and never holds real data. Lab and product share no code.

The lab implements the security-critical parts of the Penvire platform by hand, to learn where proven components succeed and where they fail. See [docs/auth-architecture-handout.md](docs/auth-architecture-handout.md) for the target architecture.

## What goes here

- All lab backend services: Identity (hand-built OpenID provider in LAB; stock Keycloak in PROD), Credentials, Tenant, Engagement, Evidence, Audit, Reports, and the BFF
- Shared libraries (`libs/`) and Gradle convention plugins (`build-logic/`)
- Local development infrastructure (`infrastructure/local/` + `devenv.nix`)
- Lab documentation: architecture, ADRs, and glossary

## Stack

Java 25, Quarkus, OpenFGA, Kafka, PostgreSQL, Traefik, and Gradle, with `devenv` as the development environment.

## Related

- [penvire-lab-contracts](https://github.com/Penvire/penvire-lab-contracts): OpenAPI, AsyncAPI, Avro, and OpenFGA contracts
- [penvire-lab-clients](https://github.com/Penvire/penvire-lab-clients): web UI and shared theme package

## License

[AGPL-3.0](LICENSE)

## Contributing

Commits must be signed and follow [Conventional Commits](https://www.conventionalcommits.org/). Pull requests are squash-merged.

## Security

See the [Penvire security policy](https://github.com/Penvire/.github/blob/main/SECURITY.md).

Lab findings may be reported as public issues. Attacking the lab is part of the project.
