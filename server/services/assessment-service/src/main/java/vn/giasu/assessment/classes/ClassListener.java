package vn.giasu.assessment.classes;

import java.util.UUID;

/** Told in the transaction that stored a period again, whether or not anything in it changed; must do nothing when called twice. */
public interface ClassListener {
    void classChanged(UUID planId);
}
