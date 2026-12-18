package com.aleksandarparipovic.marel_app.user.dto;

import lombok.Builder;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@Builder
public class UserDto {

    private Long id;
    private String username;
    private String firstName;
    private String lastName;
    private String fullName;
    /** Optional name to be shown by; null means the real name is used. */
    private String displayName;
    private String mobilePhone;
    private String emailAddress;
    private String roleName;
    private Boolean active;

    /** PENDING_APPROVAL, ACTIVE, DECLINED, SUSPENDED or ARCHIVED — the workflow state. */
    private String accountStatus;

    /**
     * In the archive: access refused by an administrator. Also true for the
     * older soft delete, which stamped {@code archived_at} alone.
     */
    private boolean archived;

    /**
     * Whether this account has a local password at all.
     *
     * <p>False for accounts provisioned through Google. The screen needs it to
     * know which controls to offer: such an account has no password to change and
     * no way to confirm identity, so it cannot change its own e-mail address
     * either — its address IS the identity Google asserts.
     *
     * <p>A boolean, never the hash or anything derived from it. This says a fact
     * about how the account signs in, which its owner already knows.
     */
    private boolean hasPassword;

    /**
     * The worker this account belongs to, or null when it belongs to none.
     *
     * <p>Null is the normal answer for administration and payroll accounts. It is
     * also what tells a profile screen to say "this account is not linked to a
     * worker" instead of showing an empty list of payslips, which would read as
     * "you have never been paid".
     */
    private Long employeeId;

    /** For the screen that sets the link, so it can show who was chosen. */
    private String employeeName;

    /**
     * Whether the linked worker's birthday is today ({@code Birthdays} decides,
     * 29-February convention included). False for an account with no worker.
     * Drives the birthday badge on the account's avatar, so a linked account
     * celebrates on the same day as the worker it belongs to.
     */
    private boolean employeeBirthdayToday;

    /**
     * The picture this person chose for themselves, or null for their initials.
     *
     * <p>Read from their own ui_settings. It is theirs to choose and chosen to
     * be seen, so showing it to a colleague reveals nothing they did not decide
     * to show — and a directory of faces is read far faster than one of names.
     *
     * <p>Only populated where a screen asked for it; the ordinary single-user
     * responses leave it null rather than reading preferences nobody wanted.
     */
    private String avatarKey;

    /**
     * The uploaded profile photo's file id, when the person chose their own
     * picture instead of a catalogue avatar. Read from the same
     * {@code ui_settings} the avatar key lives in, and populated in the same
     * places; the photo wins over the key on every screen that draws both.
     */
    private Long avatarFileId;

    /**
     * Whether this person is at the application right now.
     *
     * <p>DERIVED, never stored — a live session with a heartbeat inside the
     * threshold. There is deliberately no users.is_online: a client that crashes
     * never clears a flag, and the flag becomes a permanent lie about somebody
     * who went home.
     *
     * <p>Null where a screen did not ask, which is not the same as false.
     */
    private Boolean online;

    /**
     * When the account was made — the directory's "član od".
     *
     * <p>The creation timestamp, not {@code activatedAt}: an account made by an
     * administrator is active from birth, and the question a colleague's card
     * answers is "how long has this person been here", which starts when the
     * account did.
     */
    private java.time.OffsetDateTime memberSince;
}
