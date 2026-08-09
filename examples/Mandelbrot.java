/**
 * Renders the Mandelbrot set as ASCII.
 *
 * <p>Exercises double arithmetic, tight loops and string building — enough
 * floating point that a rounding mistake anywhere in the interpreter shows up
 * as a visibly wrong picture rather than a subtly wrong number.
 */
public class Mandelbrot {

    public static void main(String[] args) {
        int width = args.length > 0 ? Integer.parseInt(args[0]) : 72;
        int height = args.length > 1 ? Integer.parseInt(args[1]) : 24;
        int maxIterations = 200;
        String shades = " .:-=+*#%@";

        for (int y = 0; y < height; y++) {
            StringBuilder row = new StringBuilder();
            for (int x = 0; x < width; x++) {
                double cr = (x - width * 0.7) * 3.0 / width;
                double ci = (y - height / 2.0) * 2.0 / height;

                double zr = 0.0;
                double zi = 0.0;
                int i = 0;
                while (i < maxIterations && zr * zr + zi * zi < 4.0) {
                    double next = zr * zr - zi * zi + cr;
                    zi = 2.0 * zr * zi + ci;
                    zr = next;
                    i++;
                }

                row.append(i == maxIterations ? '@' : shades.charAt(i % shades.length()));
            }
            System.out.println(row.toString());
        }
    }
}
