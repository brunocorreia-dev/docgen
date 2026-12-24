-- B7.3: a result holds for the content it is about, and for no other (D-49). Both columns are the
-- hash of all the files DocGen may read in the repository. Null means that it is not known, as for
-- the rows from before this migration, and then the result is evidence of nothing.

-- What a verification ran on. Null too for the other commands, and for a verification during which
-- the files changed.
ALTER TABLE execution_command ADD COLUMN content_sha256 VARCHAR(64);

-- What a finished review looked at. Null too when the files changed while it ran.
ALTER TABLE review ADD COLUMN content_sha256 VARCHAR(64);
