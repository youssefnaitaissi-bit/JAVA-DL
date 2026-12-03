package ma.exercise;

/**
 * Checked exception thrown when processing, parsing, validating, or persisting a product JSON file fails.
 */
public class TransformedFileException extends Exception {

    /**
     * Constructs an exception with a descriptive error message.
     *
     * @param message detail message explaining the failure
     */
    public TransformedFileException(String message) {
        super(message);
    }

    /**
     * Constructs an exception with a descriptive error message and its underlying cause.
     *
     * @param message detail message explaining the failure
     * @param cause   original cause of the failure
     */
    public TransformedFileException(String message, Throwable cause) {
        super(message, cause);
    }
}
