-- Κλείδωμα της εταιρείας για τον κανόνα «κάθε εταιρεία κρατά τουλάχιστον έναν ενεργό Head of HR»
-- (απόφαση χρήστη 16/12, docs/02 §31).
--
-- Ο κανόνας ελέγχει «υπάρχει άλλος ενεργός Head of HR;» και μετά αλλάζει τη σημαία. Δύο ταυτόχρονες αλλαγές
-- (η Α παίρνει το δικαίωμα από τον Β και ο Β από την Α, ή ο admin απενεργοποιεί τον έναν) έβλεπαν η καθεμία τον
-- άλλον ως Head of HR, περνούσαν και οι δύο, και η εταιρεία έμενε χωρίς κανέναν.
--
-- Ίδιος μηχανισμός με τις αγγελίες (job_postings.version): όποια αλλαγή αφαιρεί Head of HR ανεβάζει την έκδοση της
-- εταιρείας στο commit, οπότε από δύο ταυτόχρονες η δεύτερη αποτυγχάνει με HTTP 409. Οι γραμμές που υπάρχουν
-- παίρνουν 0.

ALTER TABLE companies
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0
        COMMENT 'Optimistic lock counter: when two changes to the Heads of HR of the company meet, the second gets HTTP 409'
        AFTER id;
