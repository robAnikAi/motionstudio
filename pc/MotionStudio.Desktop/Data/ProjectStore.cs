using MotionStudio.Model;
using MotionStudio.Render;

namespace MotionStudio.Data;

/// <summary>Projects are plain JSON files plus a media folder in %APPDATA%/MotionStudio.</summary>
public sealed class ProjectStore
{
    public sealed record Entry(string Id, string Name, DateTime Updated, Scene Scene);

    public string DirectoryPath { get; }

    public ProjectStore(string? directory = null)
    {
        DirectoryPath = directory ?? Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MotionStudio", "projects");
        Directory.CreateDirectory(DirectoryPath);
        MediaStore.Root ??= Path.Combine(
            Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "MotionStudio", "media");
        Directory.CreateDirectory(MediaStore.Root);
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
            var media = MediaStore.ProjectDirectory(id);
            if (System.IO.Directory.Exists(media)) System.IO.Directory.Delete(media, true);
            MediaStore.Forget(id);
            if (!File.Exists(file)) return false;
            File.Delete(file);
            return true;
        }
        catch
        {
            return false;
        }
    }

    /// <summary>
    /// Copies a picked file into the project media folder and registers it as an
    /// asset. The same asset can be dropped on the timeline any number of times.
    /// </summary>
    public Asset? ImportAsset(Scene scene, string sourcePath, string kind)
    {
        try
        {
            if (!File.Exists(sourcePath)) return null;
            var folder = MediaStore.ProjectDirectory(scene.Id);
            var name = Path.GetFileName(sourcePath);
            var target = UniquePath(folder, Sanitize(name));
            File.Copy(sourcePath, target);

            var asset = new Asset
            {
                Name = Path.GetFileNameWithoutExtension(name),
                Kind = kind,
                File = Path.GetFileName(target),
            };
            if (kind == "audio") asset.Duration = MediaStore.DurationOf(target);
            if (kind == "image")
            {
                var (width, height) = MediaStore.ImageSize(target);
                asset.Width = width;
                asset.Height = height;
            }
            scene.AddAsset(asset);
            return asset;
        }
        catch
        {
            return null;
        }
    }

    public bool RemoveAsset(Scene scene, Asset asset)
    {
        try
        {
            var path = MediaStore.PathFor(scene, asset);
            if (path is not null && File.Exists(path)) File.Delete(path);
            scene.Assets.RemoveAll(a => a.Id == asset.Id);
            scene.Layers.RemoveAll(l => l.AssetId == asset.Id);
            Save(scene);
            return true;
        }
        catch
        {
            return false;
        }
    }

    private static string Sanitize(string name)
    {
        var invalid = Path.GetInvalidFileNameChars();
        var cleaned = new string(name.Select(c => invalid.Contains(c) ? '_' : c).ToArray()).Trim();
        if (string.IsNullOrWhiteSpace(cleaned)) cleaned = "asset";
        return Path.HasExtension(cleaned) ? cleaned : cleaned + ".bin";
    }

    private static string UniquePath(string folder, string name)
    {
        var target = Path.Combine(folder, name);
        if (!File.Exists(target)) return target;
        var baseName = Path.GetFileNameWithoutExtension(name);
        var extension = Path.GetExtension(name);
        var index = 2;
        while (true)
        {
            var candidate = Path.Combine(folder, $"{baseName}-{index}{extension}");
            if (!File.Exists(candidate)) return candidate;
            index++;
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
        try
        {
            var source = MediaStore.ProjectDirectory(scene.Id);
            var target = MediaStore.ProjectDirectory(copy.Id);
            foreach (var file in Directory.EnumerateFiles(source))
            {
                File.Copy(file, Path.Combine(target, Path.GetFileName(file)), true);
            }
        }
        catch
        {
            // A project without its media still opens; the layers show placeholders.
        }
        Save(copy);
        return copy;
    }

    public Scene Import(string text)
    {
        var scene = Scene.FromProjectText(text);
        return CreateFrom(scene);
    }
}
