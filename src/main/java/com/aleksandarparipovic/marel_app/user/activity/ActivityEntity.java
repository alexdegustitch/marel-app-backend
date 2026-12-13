package com.aleksandarparipovic.marel_app.user.activity;

/**
 * What a feed event is ABOUT — the thing the reader clicks through to.
 *
 * <p>Each carries the Serbian noun the sentence names it with and that noun's
 * grammatical gender, because the feed speaks in passive participles
 * ("Kreiran proizvodni nalog", "Arhivirana operacija", "Uneto odsustvo"): it
 * never has to guess the gender of the PERSON who acted, only of the thing.
 */
public enum ActivityEntity {
    PRODUCTION_ORDER("proizvodni nalog", Gender.M, "kreiran"),
    SAMPLE_ORDER("nalog uzoraka", Gender.M, "kreiran"),
    SCOPE_REQUEST("zahtev za razradu", Gender.M, "poslat"),
    TIME_REQUEST("zahtev za vreme izrade", Gender.M, "poslat"),
    MANUFACTURING_TIME("vreme izrade", Gender.N, "unet"),
    PRODUCT("proizvod", Gender.M, "kreiran"),
    PRODUCT_TYPE("tip proizvoda", Gender.M, "kreiran"),
    PRODUCT_FAMILY("porodica proizvoda", Gender.F, "kreiran"),
    OPERATION("operacija", Gender.F, "kreiran"),
    CUSTOMER("kupac", Gender.M, "dodat"),
    EMPLOYEE("radnik", Gender.M, "dodat"),
    KARTON("karton", Gender.M, "otvoren"),
    SHIFT("smena", Gender.F, "unet"),
    LEAVE("odsustvo", Gender.N, "unet"),
    PAYROLL_RUN("obračun", Gender.M, "pokrenut"),
    PAYROLL_ITEM("obračun radnika", Gender.M, "kreiran"),
    SETTING("parametar", Gender.M, "dodat"),
    CALENDAR_DAY("dan u kalendaru", Gender.M, "podešen"),
    /** Any table the first round does not translate: "Izmenjen zapis · Sektori". */
    RECORD("zapis", Gender.M, "dodat");

    public enum Gender { M, F, N }

    private final String noun;
    private final Gender gender;
    private final String createdVerb;

    ActivityEntity(String noun, Gender gender, String createdVerb) {
        this.noun = noun;
        this.gender = gender;
        this.createdVerb = createdVerb;
    }

    public String noun() {
        return noun;
    }

    public Gender gender() {
        return gender;
    }

    /** The masculine participle for "came into being": kreiran, dodat, unet… */
    public String createdVerb() {
        return createdVerb;
    }

    /** "kreiran" → kreiran / kreirana / kreirano, agreeing with this noun. */
    public String agree(String masculineParticiple) {
        return switch (gender) {
            case M -> masculineParticiple;
            case F -> masculineParticiple + "a";
            case N -> masculineParticiple + "o";
        };
    }
}
