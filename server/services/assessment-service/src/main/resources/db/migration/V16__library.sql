-- The tutor's library (phase 5.1).
-- deleted_with: the folder whose deletion took this row along; the folder itself and anything deleted on its own have their own id here.
CREATE TABLE library_folders (
    id           uuid         PRIMARY KEY,
    tutor_id     uuid         NOT NULL,
    parent_id    uuid         REFERENCES library_folders (id) ON DELETE SET NULL,
    name         varchar(100) NOT NULL CHECK (btrim(name) <> ''),
    starred      boolean      NOT NULL DEFAULT false,
    created_at   timestamptz  NOT NULL DEFAULT app_now(),
    deleted_at   timestamptz,
    deleted_with uuid,
    CHECK (parent_id <> id),
    CHECK ((deleted_at IS NULL) = (deleted_with IS NULL))
);
CREATE INDEX library_folders_tutor_idx ON library_folders (tutor_id, parent_id);

-- DOC and LINK have versions. LESSON and HOMEWORK are templates: content changes in place and is copied when it is used in a class.
-- in_library = false: a file given to a class directly and not kept. purged_at: gone for the tutor; the row stays for the classes that use it.
CREATE TABLE library_items (
    id           uuid          PRIMARY KEY,
    tutor_id     uuid          NOT NULL,
    folder_id    uuid          REFERENCES library_folders (id) ON DELETE SET NULL,
    kind         varchar(8)    NOT NULL CHECK (kind IN ('DOC', 'LINK', 'LESSON', 'HOMEWORK')),
    title        varchar(160)  NOT NULL CHECK (btrim(title) <> ''),
    description  varchar(1000) NOT NULL DEFAULT '',
    source       varchar(300)  NOT NULL DEFAULT '',
    subject_code varchar(32),
    level_code   varchar(32),
    topic_id     uuid          REFERENCES topics (id),
    tags         text[]        NOT NULL DEFAULT '{}',
    starred      boolean       NOT NULL DEFAULT false,
    in_library   boolean       NOT NULL DEFAULT true,
    content      jsonb,
    revision     int           NOT NULL DEFAULT 1,
    size         bigint        NOT NULL DEFAULT 0,
    created_at   timestamptz   NOT NULL DEFAULT app_now(),
    updated_at   timestamptz   NOT NULL DEFAULT app_now(),
    deleted_at   timestamptz,
    deleted_with uuid,
    purged_at    timestamptz,
    CHECK ((content IS NOT NULL) = (kind IN ('LESSON', 'HOMEWORK'))),
    CHECK ((deleted_at IS NULL) = (deleted_with IS NULL))
);
CREATE INDEX library_items_tutor_idx ON library_items (tutor_id, folder_id) WHERE purged_at IS NULL;
CREATE INDEX library_items_trash_idx ON library_items (deleted_at) WHERE deleted_at IS NOT NULL AND purged_at IS NULL;

-- The file of a version is in file_uses (kind VERSION).
CREATE TABLE item_versions (
    id         uuid          PRIMARY KEY DEFAULT gen_random_uuid(),
    item_id    uuid          NOT NULL REFERENCES library_items (id),
    no         int           NOT NULL,
    url        varchar(2000),
    created_at timestamptz   NOT NULL DEFAULT app_now(),
    UNIQUE (item_id, no)
);
