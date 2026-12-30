-- Access of AI agents (MCP server, see docs/MCP.md). Tokens are stored only as SHA-256 hashes.

-- Client applications that registered themselves (OAuth 2.0 Dynamic Client Registration).
CREATE TABLE agent_clients (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	client_name VARCHAR(100) NOT NULL,
	redirect_uris TEXT NOT NULL,
	created timestamp NOT NULL
);

-- Access that a user gave to an agent, from the page with the consent to the end of the validity of the refresh token.
CREATE TABLE agent_authorizations (
	id VARCHAR(40) NOT NULL PRIMARY KEY,
	version INTEGER NOT NULL,
	user_id VARCHAR(40) NOT NULL,
	principal_name VARCHAR(255) NOT NULL,
	client_id VARCHAR(255) NOT NULL,
	client_name VARCHAR(100) NOT NULL,
	resource VARCHAR(255) NOT NULL,
	scopes VARCHAR(1000) NOT NULL,
	authorization_request TEXT NOT NULL,
	state_hash VARCHAR(64) DEFAULT NULL,
	code_hash VARCHAR(64) DEFAULT NULL,
	code_expires timestamp DEFAULT NULL,
	code_used BOOLEAN NOT NULL DEFAULT FALSE,
	access_token_hash VARCHAR(64) DEFAULT NULL,
	access_token_expires timestamp DEFAULT NULL,
	refresh_token_hash VARCHAR(64) DEFAULT NULL,
	refresh_token_expires timestamp DEFAULT NULL,
	previous_refresh_token_hash VARCHAR(64) DEFAULT NULL,
	created timestamp NOT NULL,
	modified timestamp NOT NULL,
	expires timestamp NOT NULL
);

ALTER TABLE agent_authorizations ADD CONSTRAINT agent_authorizations_user_fk FOREIGN KEY (user_id) REFERENCES users (id);
CREATE INDEX idx_agent_authorizations_user_id ON agent_authorizations (user_id);
CREATE INDEX idx_agent_authorizations_client_id ON agent_authorizations (client_id);
CREATE INDEX idx_agent_authorizations_expires ON agent_authorizations (expires);
CREATE UNIQUE INDEX idx_agent_authorizations_state ON agent_authorizations (state_hash);
CREATE UNIQUE INDEX idx_agent_authorizations_code ON agent_authorizations (code_hash);
CREATE UNIQUE INDEX idx_agent_authorizations_access ON agent_authorizations (access_token_hash);
CREATE UNIQUE INDEX idx_agent_authorizations_refresh ON agent_authorizations (refresh_token_hash);
CREATE INDEX idx_agent_authorizations_previous_refresh ON agent_authorizations (previous_refresh_token_hash);

-- Who did the operation in the name of the user, for example "agent". Empty: the user.
ALTER TABLE user_activity_log ADD COLUMN impersonator VARCHAR(20) DEFAULT NULL;
-- Keys of localisations and names of files are longer than ids. A longer limit does not rewrite the table.
ALTER TABLE user_activity_log ALTER COLUMN entity_id TYPE VARCHAR(128);
