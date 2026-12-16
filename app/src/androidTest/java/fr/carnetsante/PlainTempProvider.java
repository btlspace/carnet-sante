package fr.carnetsante;

/** The test document provider that cannot rename. */
public class PlainTempProvider extends TempDocumentsProvider {
    public PlainTempProvider() {
        super(false);
    }
}
