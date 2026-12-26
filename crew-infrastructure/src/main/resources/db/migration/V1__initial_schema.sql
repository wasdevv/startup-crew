CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE users (
    id uuid PRIMARY KEY,
    email text NOT NULL,
    password_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX users_email_key ON users (lower(email));

CREATE TABLE ventures (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    name text NOT NULL,
    pitch text NOT NULL,
    market text NOT NULL,
    budget_micros bigint NOT NULL CHECK (budget_micros > 0),
    extra_instructions text NOT NULL DEFAULT '',
    created_at timestamptz NOT NULL
);
CREATE INDEX ventures_owner_idx ON ventures (owner_id, created_at DESC, id);

CREATE TABLE agent_runs (
    id uuid PRIMARY KEY,
    venture_id uuid NOT NULL REFERENCES ventures (id) ON DELETE CASCADE,
    agent_id text NOT NULL,
    revision integer NOT NULL CHECK (revision > 0),
    status text NOT NULL CHECK (status IN (
        'QUEUED', 'RUNNING', 'AWAITING_REVIEW', 'APPROVED', 'CHANGES_REQUESTED', 'FAILED', 'CANCELLED')),
    feedback text NOT NULL DEFAULT '',
    prompt_version text NOT NULL,
    stop_reason text,
    failure_detail text,
    created_at timestamptz NOT NULL,
    started_at timestamptz,
    finished_at timestamptz,
    lease_owner text,
    lease_until timestamptz,
    UNIQUE (venture_id, agent_id, revision)
);
CREATE UNIQUE INDEX agent_runs_one_active ON agent_runs (venture_id, agent_id)
    WHERE status IN ('QUEUED', 'RUNNING', 'AWAITING_REVIEW');
CREATE UNIQUE INDEX agent_runs_one_approved ON agent_runs (venture_id, agent_id) WHERE status = 'APPROVED';
CREATE INDEX agent_runs_queue_idx ON agent_runs (created_at, id) WHERE status = 'QUEUED';
CREATE INDEX agent_runs_lease_idx ON agent_runs (lease_until) WHERE status = 'RUNNING';

CREATE TABLE run_inputs (
    run_id uuid NOT NULL REFERENCES agent_runs (id) ON DELETE CASCADE,
    agent_id text NOT NULL,
    input_run_id uuid NOT NULL REFERENCES agent_runs (id) ON DELETE CASCADE,
    PRIMARY KEY (run_id, agent_id)
);
CREATE INDEX run_inputs_input_idx ON run_inputs (input_run_id);

CREATE TABLE deliverables (
    run_id uuid PRIMARY KEY REFERENCES agent_runs (id) ON DELETE CASCADE,
    content jsonb NOT NULL,
    claims integer NOT NULL CHECK (claims >= 0),
    unsupported_claims integer NOT NULL CHECK (unsupported_claims >= 0)
);

CREATE TABLE sources (
    run_id uuid NOT NULL REFERENCES agent_runs (id) ON DELETE CASCADE,
    position integer NOT NULL,
    ref text NOT NULL,
    type text NOT NULL,
    title text NOT NULL,
    location text NOT NULL,
    body text NOT NULL,
    PRIMARY KEY (run_id, ref)
);

CREATE TABLE run_events (
    sequence bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    venture_id uuid NOT NULL REFERENCES ventures (id) ON DELETE CASCADE,
    run_id uuid NOT NULL REFERENCES agent_runs (id) ON DELETE CASCADE,
    type text NOT NULL,
    detail text NOT NULL,
    created_at timestamptz NOT NULL
);
CREATE INDEX run_events_venture_idx ON run_events (venture_id, sequence);
CREATE INDEX run_events_run_idx ON run_events (run_id, sequence);

CREATE TABLE llm_calls (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    venture_id uuid NOT NULL REFERENCES ventures (id) ON DELETE CASCADE,
    run_id uuid NOT NULL REFERENCES agent_runs (id) ON DELETE CASCADE,
    model text NOT NULL,
    input_tokens bigint NOT NULL,
    output_tokens bigint NOT NULL,
    cache_read_tokens bigint NOT NULL,
    cache_write_tokens bigint NOT NULL,
    web_searches bigint NOT NULL,
    cost_micros bigint,
    stop_reason text NOT NULL,
    created_at timestamptz NOT NULL
);
CREATE INDEX llm_calls_venture_idx ON llm_calls (venture_id);
CREATE INDEX llm_calls_run_idx ON llm_calls (run_id);

CREATE TABLE documents (
    id uuid PRIMARY KEY,
    venture_id uuid NOT NULL REFERENCES ventures (id) ON DELETE CASCADE,
    run_id uuid REFERENCES agent_runs (id) ON DELETE CASCADE,
    origin text NOT NULL CHECK (origin IN ('UPLOAD', 'DELIVERABLE')),
    name text NOT NULL,
    content_hash text NOT NULL,
    chunk_count integer NOT NULL CHECK (chunk_count > 0),
    created_at timestamptz NOT NULL,
    UNIQUE (venture_id, content_hash)
);
CREATE UNIQUE INDEX documents_run_key ON documents (run_id) WHERE run_id IS NOT NULL;

CREATE TABLE document_chunks (
    document_id uuid NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    position integer NOT NULL,
    location text NOT NULL,
    body text NOT NULL,
    embedding_model text NOT NULL,
    embedding vector(768) NOT NULL,
    search tsvector GENERATED ALWAYS AS (to_tsvector('portuguese', body)) STORED,
    PRIMARY KEY (document_id, position)
);
CREATE INDEX document_chunks_embedding_idx ON document_chunks USING hnsw (embedding vector_cosine_ops);
CREATE INDEX document_chunks_search_idx ON document_chunks USING gin (search);
