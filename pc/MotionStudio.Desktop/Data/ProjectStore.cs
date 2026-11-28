using MotionStudio.Model;

namespace MotionStudio.Data;

/// <summary>Projects are plain JSON files in %APPDATA%/MotionStudio/projects.</summary>
public sealed class ProjectStore
{
    public sealed record Entry(string Id, string Name, DateTime Updated, Scene Scene);

    public string DirectoryPath { get; }

    public ProjectStore(string? directory = null)
    {
        DirectoryPath = directory ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MotionStudio", "projects");
        Directory.CreateDirectory(DirectoryPath);
    }

    public List<Entry> Entries()
    {
        var result = new List<Entry>();
        foreach (var file in Directory.EnumerateFiles(DirectoryPath, "*.json"))
        {
            try
            {
                var scene = Scene.FromProjectText(File.ReadAllText(file));
                result.Add(new Entry(Path.GetFileNameWithoutExtension(file), scene.Name, File.GetLastWriteTime(file), scene));
            }
            catch
            {
                // A broken project file must not break the list.
            }
        }
        return result.OrderByDescending(e => e.Updated).ToList();
    }

    public bool Save(Scene scene)
    {
        try
        {
            var target = Path.Combine(DirectoryPath, $"{scene.Id}.json");
            var temp = target + ".tmp";
            File.WriteAllText(temp, scene.ToProjectString());
            if (File.Exists(target)) File.Delete(target);
            File.Move(temp, target);
            return true;
        }
        catch
        {
            return false;
        }
    }

    public Scene? Load(string id)
    {
        var file = Path.Combine(DirectoryPath, $"{id}.json");
        if (!File.Exists(file)) return null;
        try
        {
            return Scene.FromProjectText(File.ReadAllText(file));
        }
        catch
        {
            return null;
        }
    }

    public bool Delete(string id)
    {
        try
        {
            var file = Path.Combine(DirectoryPath, $"{id}.json");
            if (!File.Exists(file)) return false;
            File.Delete(file);
            return true;
        }
        catch
        {
            return false;
        }
    }

    public Scene CreateFrom(Scene scene)
    {
        scene.Id = "S" + Guid.NewGuid().ToString("N")[..10];
        Save(scene);
        return scene;
    }

    public Scene Duplicate(Scene scene)
    {
        var copy = Scene.FromProjectText(scene.ToProjectString());
        copy.Id = "S" + Guid.NewGuid().ToString("N")[..10];
        copy.Name = scene.Name + " copy";
        Save(copy);
        return copy;
    }

    public Scene Import(string text)
    {
        var scene = Scene.FromProjectText(text);
        return CreateFrom(scene);
    }
}
