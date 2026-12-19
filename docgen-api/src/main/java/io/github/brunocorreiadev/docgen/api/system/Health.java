package io.github.brunocorreiadev.docgen.api.system;

/** Contract schema {@code Health}: the server answers, nothing more. */
public record Health(String status) {

  public static final Health UP = new Health("UP");
}
