-- B7.2 review: the permissions a file had before DocGen deleted it, as in "rwxr-x--x". Deleting it
-- takes them away, so they are recorded before the first write: a run that finds the change set
-- half done after a crash needs them to put the file back as it was. Null for the other files, and
-- where the file system has no such permissions (Windows).
ALTER TABLE execution_file ADD COLUMN before_permissions VARCHAR(9);
