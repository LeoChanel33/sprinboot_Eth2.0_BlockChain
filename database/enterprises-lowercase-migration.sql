-- Apply once to eth20 on the existing MySQL database.
-- Rename the table without rebuilding or reseeding it; preserve all rows and constraints.
RENAME TABLE Enterprises TO enterprises;
