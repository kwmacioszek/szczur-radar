-- A notification its recipient dismissed (notification-dismiss, #239): deleted_at is when, NULL while it is active.
-- The row stays, so uq_notifications_recipient_kind_run (V9) still holds: a run reported again creates no second
-- notification and raises no second alert. Only a read one can be dismissed (ck_notifications_deleted_read). The
-- list and the count of unread take only the active ones; ix_notifications_recipient_created is enough for them.
-- The rows already written are active.
-- Fix-forward: never edit a migration once deployed; correct it with a new one.

ALTER TABLE notifications
    ADD COLUMN deleted_at TIMESTAMPTZ NULL,
    ADD CONSTRAINT ck_notifications_deleted_read CHECK (deleted_at IS NULL OR read_at IS NOT NULL);
