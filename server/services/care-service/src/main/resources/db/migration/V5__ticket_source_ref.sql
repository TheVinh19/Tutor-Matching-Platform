-- The chat answer a ticket was made from: one answer, one ticket, also when the button is pressed on two devices at once.
ALTER TABLE tickets ADD COLUMN source_ref uuid UNIQUE;
