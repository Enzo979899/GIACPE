CREATE TABLE exceptional_incident_closure_grants (
    user_id UUID PRIMARY KEY REFERENCES users (id) ON DELETE CASCADE
);
