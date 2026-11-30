-- Registered OAuth clients (ADR 0002: no dynamic registration). Redirect URIs match exactly, so they
-- are stored verbatim; the lists are arrays because they are only ever read with their client.
create table oauth_clients (
    client_id              text   primary key,
    redirect_uris          text[] not null,
    allowed_scopes         text[] not null,
    allowed_audiences      text[] not null,
    id_token_algorithm     text   not null check (id_token_algorithm in ('ML_DSA_65', 'RS256')),
    access_token_algorithm text   not null check (access_token_algorithm in ('ML_DSA_65', 'RS256')),

    constraint oauth_clients_client_id_not_blank
        check (btrim(client_id) <> ''),
    constraint oauth_clients_has_redirect_uri
        check (cardinality(redirect_uris) > 0),
    constraint oauth_clients_has_scope
        check (cardinality(allowed_scopes) > 0),
    constraint oauth_clients_has_audience
        check (cardinality(allowed_audiences) > 0)
);
