/**
 * Conway's Game of Life, seeded with a glider.
 *
 * <p>Two-dimensional arrays, which are arrays of references to arrays — so this
 * is where {@code multianewarray} and {@code aaload} earn their keep.
 */
public class Life {

    private static final int WIDTH = 20;
    private static final int HEIGHT = 12;

    public static void main(String[] args) {
        int generations = args.length > 0 ? Integer.parseInt(args[0]) : 4;
        boolean[][] grid = new boolean[HEIGHT][WIDTH];

        // A glider, which walks diagonally forever on an infinite board.
        grid[1][2] = true;
        grid[2][3] = true;
        grid[3][1] = true;
        grid[3][2] = true;
        grid[3][3] = true;

        for (int generation = 0; generation <= generations; generation++) {
            System.out.println("generation " + generation);
            render(grid);
            grid = step(grid);
        }
    }

    private static boolean[][] step(boolean[][] grid) {
        boolean[][] next = new boolean[HEIGHT][WIDTH];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                int neighbours = countNeighbours(grid, x, y);
                next[y][x] = neighbours == 3 || (grid[y][x] && neighbours == 2);
            }
        }
        return next;
    }

    private static int countNeighbours(boolean[][] grid, int x, int y) {
        int count = 0;
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                if (dx == 0 && dy == 0) {
                    continue;
                }
                int nx = x + dx;
                int ny = y + dy;
                if (nx >= 0 && nx < WIDTH && ny >= 0 && ny < HEIGHT && grid[ny][nx]) {
                    count++;
                }
            }
        }
        return count;
    }

    private static void render(boolean[][] grid) {
        for (boolean[] row : grid) {
            StringBuilder line = new StringBuilder();
            for (boolean cell : row) {
                line.append(cell ? '#' : '.');
            }
            System.out.println(line.toString());
        }
    }
}
