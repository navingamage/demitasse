/**
 * The sieve of Eratosthenes.
 *
 * <p>A boolean array plus a doubly nested loop: the shortest program that
 * depends on {@code baload}/{@code bastore} narrowing correctly and on a
 * backward branch landing on an instruction boundary.
 */
public class Sieve {

    public static void main(String[] args) {
        int limit = args.length > 0 ? Integer.parseInt(args[0]) : 100;
        boolean[] composite = new boolean[limit + 1];

        for (int n = 2; (long) n * n <= limit; n++) {
            if (!composite[n]) {
                for (int multiple = n * n; multiple <= limit; multiple += n) {
                    composite[multiple] = true;
                }
            }
        }

        int count = 0;
        StringBuilder line = new StringBuilder();
        for (int n = 2; n <= limit; n++) {
            if (!composite[n]) {
                count++;
                line.append(n).append(' ');
                if (count % 10 == 0) {
                    System.out.println(line.toString().trim());
                    line = new StringBuilder();
                }
            }
        }
        if (line.length() > 0) {
            System.out.println(line.toString().trim());
        }
        System.out.println(count + " primes up to " + limit);
    }
}
