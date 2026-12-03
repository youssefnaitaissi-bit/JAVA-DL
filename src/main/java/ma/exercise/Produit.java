package ma.exercise;

import java.math.BigDecimal;
import java.util.Objects;

/**
 * Represents a product parsed from JSON and persisted in SQLite.
 */
public class Produit {

    private Integer id;
    private String nom;
    private BigDecimal prix;
    private Integer quantite;

    /**
     * Default constructor required by Jackson deserialization.
     */
    public Produit() {
    }

    /**
     * Creates a product with all required attributes.
     *
     * @param id       unique product identifier
     * @param nom      product name
     * @param prix     product unit price
     * @param quantite available quantity
     */
    public Produit(Integer id, String nom, BigDecimal prix, Integer quantite) {
        this.id = id;
        this.nom = nom;
        this.prix = prix;
        this.quantite = quantite;
    }

    public Integer getId() {
        return id;
    }

    public void setId(Integer id) {
        this.id = id;
    }

    public String getNom() {
        return nom;
    }

    public void setNom(String nom) {
        this.nom = nom;
    }

    public BigDecimal getPrix() {
        return prix;
    }

    public void setPrix(BigDecimal prix) {
        this.prix = prix;
    }

    public Integer getQuantite() {
        return quantite;
    }

    public void setQuantite(Integer quantite) {
        this.quantite = quantite;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Produit produit)) {
            return false;
        }
        return Objects.equals(id, produit.id)
                && Objects.equals(nom, produit.nom)
                && (prix == null ? produit.prix == null : produit.prix != null && prix.compareTo(produit.prix) == 0)
                && Objects.equals(quantite, produit.quantite);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, nom, prix != null ? prix.stripTrailingZeros() : null, quantite);
    }

    @Override
    public String toString() {
        return "Produit{"
                + "id=" + id
                + ", nom='" + nom + '\''
                + ", prix=" + prix
                + ", quantite=" + quantite
                + '}';
    }
}
